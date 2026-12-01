package fr.miage.collectivit.loyaltyservice.infrastructure.adapter.in.web.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Strictly anonymized daily aggregate of loyalty points movements per store and source channel
 * (SLE-63 / SLE-313). Contains zero customer identifiers or personal data.
 */
public record StoreDailyPointsAggregateDto(
    UUID storeUid,
    LocalDate metricDate,
    String sourceType,
    BigDecimal pointsEarned,
    BigDecimal pointsRedeemed,
    long earnTransactionCount,
    long redeemTransactionCount) {}
