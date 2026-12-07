package fr.miage.collectivit.loyaltyservice.infrastructure.adapter.out.persistence.repository;

import fr.miage.collectivit.loyaltyservice.domain.model.PointsTransactionType;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Non-PII projection row for internal loyalty analytics aggregation (SLE-63 / SLE-313). Selects
 * strictly anonymous store/points fields without ever loading userId or clientCode.
 */
public record AnonymizedPointsMovementRow(
    UUID storeUid,
    PointsTransactionType type,
    String sourceType,
    BigDecimal points,
    Instant createdAt) {}
