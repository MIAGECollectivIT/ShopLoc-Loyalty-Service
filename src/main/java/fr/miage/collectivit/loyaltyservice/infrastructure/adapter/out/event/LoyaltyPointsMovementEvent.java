package fr.miage.collectivit.loyaltyservice.infrastructure.adapter.out.event;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Strictly anonymized Kafka event published whenever loyalty points are earned or redeemed for a
 * store (SLE-63 / SLE-313). Contains zero customer PII (no userId, clientCode, email, or name).
 */
public record LoyaltyPointsMovementEvent(
    String transactionReference,
    UUID storeUid,
    String movementType,
    BigDecimal points,
    String sourceType,
    Instant occurredAt) {}
