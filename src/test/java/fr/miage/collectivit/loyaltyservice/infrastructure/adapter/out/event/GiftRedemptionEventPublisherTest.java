package fr.miage.collectivit.loyaltyservice.infrastructure.adapter.out.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import fr.miage.collectivit.loyaltyservice.domain.model.MerchantLoyaltyRate;
import fr.miage.collectivit.loyaltyservice.domain.port.out.GiftRedemptionEventPublisherPort.GiftRedemptionPayload;
import fr.miage.collectivit.loyaltyservice.domain.port.out.MerchantLoyaltyRatePersistencePort;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.kafka.core.KafkaTemplate;

@DisplayName("GiftRedemptionEventPublisher Unit Tests (SLE-62)")
class GiftRedemptionEventPublisherTest {

  @Test
  @DisplayName("Publishes anonymized GiftRedeemedEvent with computed euro market value")
  @SuppressWarnings("unchecked")
  void shouldPublishGiftRedeemedEventWithMarketValue() {
    KafkaTemplate<String, Object> kafkaTemplate = mock(KafkaTemplate.class);
    MerchantLoyaltyRatePersistencePort ratePort = mock(MerchantLoyaltyRatePersistencePort.class);

    UUID storeUid = UUID.randomUUID();
    UUID giftUid = UUID.randomUUID();
    // 10 EUR => 100 pts => 1 pt = 0.10 EUR => 50 pts = 5.00 EUR, 100 pts = 10.00 EUR
    when(ratePort.findByStoreUid(storeUid))
        .thenReturn(
            Optional.of(
                new MerchantLoyaltyRate(
                    storeUid, new BigDecimal("10.00"), new BigDecimal("100.0"))));
    when(kafkaTemplate.send(
            eq("shoploc.loyalty.gift-redemptions"),
            eq(storeUid.toString()),
            org.mockito.ArgumentMatchers.any()))
        .thenReturn(new CompletableFuture<>());

    GiftRedemptionEventPublisher publisher =
        new GiftRedemptionEventPublisher(
            kafkaTemplate, ratePort, "shoploc.loyalty.gift-redemptions");

    Instant now = Instant.parse("2026-12-08T14:00:00Z");
    publisher.publishGiftRedemptions(
        List.of(
            new GiftRedemptionPayload(
                "TX-1:" + giftUid,
                storeUid,
                giftUid,
                "Café offert",
                2,
                50,
                100,
                "PHYSICAL_GIFT",
                now)));

    ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
    verify(kafkaTemplate)
        .send(
            eq("shoploc.loyalty.gift-redemptions"),
            eq(storeUid.toString()),
            captor.capture());

    GiftRedeemedEvent event = (GiftRedeemedEvent) captor.getValue();
    assertThat(event.storeUid()).isEqualTo(storeUid);
    assertThat(event.giftUid()).isEqualTo(giftUid);
    assertThat(event.giftName()).isEqualTo("Café offert");
    assertThat(event.quantity()).isEqualTo(2);
    assertThat(event.unitMarketValueEur()).isEqualByComparingTo("5.00");
    assertThat(event.totalMarketValueEur()).isEqualByComparingTo("10.00");
    assertThat(event.sourceType()).isEqualTo("PHYSICAL_GIFT");
    assertThat(event.occurredAt()).isEqualTo(now);
  }
}

