package fr.miage.collectivit.loyaltyservice.infrastructure.adapter.out.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import fr.miage.collectivit.loyaltyservice.config.KafkaTopicConfig;
import fr.miage.collectivit.loyaltyservice.domain.model.PointsTransaction;
import fr.miage.collectivit.loyaltyservice.domain.model.PointsTransactionType;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.kafka.core.KafkaTemplate;

@DisplayName("LoyaltyPointsEventPublisher Tests (SLE-63 / SLE-313)")
class LoyaltyPointsEventPublisherTest {

  private static final UUID STORE_UID = UUID.fromString("1fd167dd-5329-4fc5-a089-2c41899e9de2");

  @Test
  @SuppressWarnings("unchecked")
  @DisplayName("Should publish anonymized movement event keyed by storeUid without customer PII")
  void shouldPublishAnonymizedEvent() {
    KafkaTemplate<String, Object> kafkaTemplate = mock(KafkaTemplate.class);
    when(kafkaTemplate.send(any(), any(), any()))
        .thenReturn(CompletableFuture.completedFuture(null));

    LoyaltyPointsEventPublisher publisher =
        new LoyaltyPointsEventPublisher(
            kafkaTemplate, KafkaTopicConfig.LOYALTY_POINTS_EVENTS_TOPIC);

    Instant now = Instant.parse("2026-11-25T14:00:00Z");
    PointsTransaction tx =
        new PointsTransaction(
            1L,
            UUID.randomUUID(),
            "TX-PHYS-001",
            "secret-user-id-123",
            STORE_UID,
            "Boulangerie du Théâtre",
            PointsTransactionType.EARN,
            new BigDecimal("18.5"),
            new BigDecimal("100.0"),
            "PHYSICAL_PAYMENT",
            "Gain de points",
            now);

    publisher.publishAfterCommit(tx);

    ArgumentCaptor<Object> payloadCaptor = ArgumentCaptor.forClass(Object.class);
    verify(kafkaTemplate)
        .send(
            eq(KafkaTopicConfig.LOYALTY_POINTS_EVENTS_TOPIC),
            eq(STORE_UID.toString()),
            payloadCaptor.capture());

    LoyaltyPointsMovementEvent event = (LoyaltyPointsMovementEvent) payloadCaptor.getValue();
    assertThat(event.transactionReference()).isEqualTo("TX-PHYS-001");
    assertThat(event.storeUid()).isEqualTo(STORE_UID);
    assertThat(event.movementType()).isEqualTo("EARN");
    assertThat(event.points()).isEqualByComparingTo("18.5");
    assertThat(event.sourceType()).isEqualTo("PHYSICAL_PAYMENT");
    assertThat(event.occurredAt()).isEqualTo(now);
  }

  @Test
  @SuppressWarnings("unchecked")
  @DisplayName("Should skip publication when storeUid is null")
  void shouldSkipWhenStoreUidIsNull() {
    KafkaTemplate<String, Object> kafkaTemplate = mock(KafkaTemplate.class);
    LoyaltyPointsEventPublisher publisher =
        new LoyaltyPointsEventPublisher(
            kafkaTemplate, KafkaTopicConfig.LOYALTY_POINTS_EVENTS_TOPIC);

    PointsTransaction tx =
        new PointsTransaction(
            1L,
            UUID.randomUUID(),
            "TX-NO-STORE",
            "user-1",
            null,
            null,
            PointsTransactionType.EARN,
            new BigDecimal("10.0"),
            new BigDecimal("10.0"),
            "ORDER_CLICK_AND_COLLECT",
            "desc",
            Instant.now());

    publisher.publishAfterCommit(tx);

    verify(kafkaTemplate, never()).send(any(), any(), any());
  }
}
