package fr.miage.collectivit.loyaltyservice.infrastructure.adapter.out.event;

import fr.miage.collectivit.loyaltyservice.config.KafkaTopicConfig;
import fr.miage.collectivit.loyaltyservice.domain.model.MerchantLoyaltyRate;
import fr.miage.collectivit.loyaltyservice.domain.port.out.GiftRedemptionEventPublisherPort;
import fr.miage.collectivit.loyaltyservice.domain.port.out.MerchantLoyaltyRatePersistencePort;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.KafkaException;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Publishes strictly anonymized gift redemption events to Kafka after DB transaction commit for
 * Observability Service profitability analytics (SLE-62).
 */
@Slf4j
@Component
@SuppressWarnings("PMD.LawOfDemeter")
public class GiftRedemptionEventPublisher implements GiftRedemptionEventPublisherPort {

  private final KafkaTemplate<String, Object> kafkaTemplate;
  private final MerchantLoyaltyRatePersistencePort loyaltyRatePersistencePort;
  private final String topicName;

  @Autowired
  public GiftRedemptionEventPublisher(
      @Autowired(required = false) KafkaTemplate<String, Object> kafkaTemplate,
      @Autowired(required = false) MerchantLoyaltyRatePersistencePort loyaltyRatePersistencePort,
      @Value(
              "${application.kafka.topics.loyalty-gift-redemptions:"
                  + KafkaTopicConfig.LOYALTY_GIFT_REDEMPTIONS_TOPIC
                  + "}")
          String topicName) {
    this.kafkaTemplate = kafkaTemplate;
    this.loyaltyRatePersistencePort = loyaltyRatePersistencePort;
    this.topicName = topicName;
  }

  @Override
  public void publishGiftRedemptions(List<GiftRedemptionPayload> redemptions) {
    if (kafkaTemplate == null || redemptions == null || redemptions.isEmpty()) {
      return;
    }
    Map<UUID, MerchantLoyaltyRate> rateCache = new ConcurrentHashMap<>();
    List<GiftRedeemedEvent> events =
        redemptions.stream()
            .filter(r -> r != null && r.storeUid() != null && r.giftUid() != null)
            .map(r -> toEvent(r, rateCache))
            .toList();
    if (events.isEmpty()) {
      return;
    }

    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.registerSynchronization(
          new TransactionSynchronization() {
            @Override
            public void afterCommit() {
              events.forEach(GiftRedemptionEventPublisher.this::sendSafely);
            }
          });
    } else {
      events.forEach(this::sendSafely);
    }
  }

  private GiftRedeemedEvent toEvent(
      GiftRedemptionPayload payload, Map<UUID, MerchantLoyaltyRate> rateCache) {
    MerchantLoyaltyRate rate =
        rateCache.computeIfAbsent(payload.storeUid(), this::resolveStoreRate);
    BigDecimal unitValueEur = pointsToEur(payload.unitPointsCost(), rate);
    BigDecimal totalValueEur = pointsToEur(payload.totalPointsCost(), rate);
    String sourceType = payload.sourceType() != null ? payload.sourceType() : "UNKNOWN";
    Instant occurredAt = payload.occurredAt() != null ? payload.occurredAt() : Instant.now();

    return new GiftRedeemedEvent(
        payload.transactionReference(),
        payload.storeUid(),
        payload.giftUid(),
        payload.giftName(),
        payload.quantity(),
        payload.unitPointsCost(),
        payload.totalPointsCost(),
        unitValueEur,
        totalValueEur,
        sourceType,
        occurredAt);
  }

  private MerchantLoyaltyRate resolveStoreRate(UUID storeUid) {
    if (loyaltyRatePersistencePort == null) {
      return MerchantLoyaltyRate.defaultForStore(storeUid);
    }
    return loyaltyRatePersistencePort
        .findByStoreUid(storeUid)
        .orElseGet(() -> MerchantLoyaltyRate.defaultForStore(storeUid));
  }

  private static BigDecimal pointsToEur(int points, MerchantLoyaltyRate rate) {
    if (points <= 0
        || rate == null
        || rate.getPointsReward() == null
        || rate.getPointsReward().compareTo(BigDecimal.ZERO) <= 0
        || rate.getEuroAmount() == null) {
      return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
    }
    return BigDecimal.valueOf(points)
        .multiply(rate.getEuroAmount())
        .divide(rate.getPointsReward(), 2, RoundingMode.HALF_UP);
  }

  private void sendSafely(GiftRedeemedEvent event) {
    try {
      String partitionKey = event.storeUid().toString();
      kafkaTemplate
          .send(topicName, partitionKey, event)
          .whenComplete(
              (result, ex) -> {
                if (ex != null && log.isWarnEnabled()) {
                  log.warn(
                      "Failed to publish gift redemption event {} to {}: {}",
                      event.transactionReference(),
                      topicName,
                      ex.getMessage());
                }
              });
    } catch (KafkaException | IllegalStateException ex) {
      if (log.isWarnEnabled()) {
        log.warn(
            "Unable to dispatch gift redemption event {} to {}: {}",
            event.transactionReference(),
            topicName,
            ex.getMessage());
      }
    }
  }
}
