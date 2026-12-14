package fr.miage.collectivit.loyaltyservice.infrastructure.adapter.in.web.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Anonymized daily aggregate of VFP mobility benefits (parking sessions and transit tickets) for
 * Observability Service economic impact analytics (SLE-64).
 */
public record MobilityBenefitDailyAggregateDto(
    LocalDate metricDate,
    String benefitType,
    long usageCount,
    BigDecimal unitCostEur,
    BigDecimal totalCostEur) {}

