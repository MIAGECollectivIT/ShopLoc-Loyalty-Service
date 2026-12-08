package fr.miage.collectivit.loyaltyservice.infrastructure.adapter.out.event;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Strictly anonymized Kafka event published whenever loyalty gifts are redeemed for a store
 * (SLE-62). Contains zero customer PII.
 */
public record GiftRedeemedEvent(
    String transactionReference,
    UUID storeUid,
    UUID giftUid,
    String giftName,
    int quantity,
    int unitPointsCost,
    int totalPointsCost,
    BigDecimal unitMarketValueEur,
    BigDecimal totalMarketValueEur,
    String sourceType,
    Instant occurredAt) {}

