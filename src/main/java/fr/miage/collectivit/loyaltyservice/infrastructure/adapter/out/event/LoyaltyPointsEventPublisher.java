package fr.miage.collectivit.loyaltyservice.infrastructure.adapter.out.event;

import fr.miage.collectivit.loyaltyservice.config.KafkaTopicConfig;
import fr.miage.collectivit.loyaltyservice.domain.model.PointsTransaction;
import java.time.Instant;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.KafkaException;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Publishes strictly anonymized loyalty points movement events to Kafka for downstream analytics
 * (Observability Service - SLE-63 / SLE-313). Events are published after DB transaction commit when
 * an active transaction exists, and Kafka errors never roll back business operations.
 */
@Slf4j
@Component
@SuppressWarnings("PMD.LawOfDemeter")
public class LoyaltyPointsEventPublisher {

  private final KafkaTemplate<String, Object> kafkaTemplate;
  private final String topicName;

  @Autowired
  public LoyaltyPointsEventPublisher(
      @Autowired(required = false) KafkaTemplate<String, Object> kafkaTemplate,
      @Value(
              "${application.kafka.topics.loyalty-points-events:"
                  + KafkaTopicConfig.LOYALTY_POINTS_EVENTS_TOPIC
                  + "}")
          String topicName) {
    this.kafkaTemplate = kafkaTemplate;
    this.topicName = topicName;
  }

  public void publishAfterCommit(PointsTransaction transaction) {
    if (kafkaTemplate == null || transaction == null || transaction.storeUid() == null) {
      return;
    }
    LoyaltyPointsMovementEvent event = toAnonymizedEvent(transaction);
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.registerSynchronization(
          new TransactionSynchronization() {
            @Override
            public void afterCommit() {
              sendSafely(event);
            }
          });
    } else {
      sendSafely(event);
    }
  }

  private LoyaltyPointsMovementEvent toAnonymizedEvent(PointsTransaction tx) {
    String sourceType = tx.sourceType() != null ? tx.sourceType() : "UNKNOWN";
    Instant occurredAt = tx.createdAt() != null ? tx.createdAt() : Instant.now();
    return new LoyaltyPointsMovementEvent(
        tx.transactionReference(),
        tx.storeUid(),
        tx.type().name(),
        tx.points(),
        sourceType,
        occurredAt);
  }

  private void sendSafely(LoyaltyPointsMovementEvent event) {
    try {
      String partitionKey = event.storeUid().toString();
      kafkaTemplate
          .send(topicName, partitionKey, event)
          .whenComplete(
              (result, ex) -> {
                if (ex != null && log.isWarnEnabled()) {
                  log.warn(
                      "Failed to publish anonymized loyalty movement event {} to {}: {}",
                      event.transactionReference(),
                      topicName,
                      ex.getMessage());
                }
              });
    } catch (KafkaException | IllegalStateException ex) {
      if (log.isWarnEnabled()) {
        log.warn(
            "Unable to dispatch anonymized loyalty movement event {} to {}: {}",
            event.transactionReference(),
            topicName,
            ex.getMessage());
      }
    }
  }
}
