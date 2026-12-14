package fr.miage.collectivit.loyaltyservice.application.service;

import fr.miage.collectivit.loyaltyservice.domain.model.PointsTransactionType;
import fr.miage.collectivit.loyaltyservice.infrastructure.adapter.in.web.dto.MobilityBenefitDailyAggregateDto;
import fr.miage.collectivit.loyaltyservice.infrastructure.adapter.in.web.dto.StoreDailyPointsAggregateDto;
import fr.miage.collectivit.loyaltyservice.infrastructure.adapter.out.persistence.SpringDataVfpTransitTicketRepository;
import fr.miage.collectivit.loyaltyservice.infrastructure.adapter.out.persistence.repository.AnonymizedPointsMovementRow;
import fr.miage.collectivit.loyaltyservice.infrastructure.adapter.out.persistence.repository.SpringDataUserPointsTransactionRepository;
import fr.miage.collectivit.loyaltyservice.infrastructure.adapter.out.persistence.repository.SpringDataVfpParkingSessionRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Computes strictly anonymized daily points aggregates per store and source channel for downstream
 * Observability Service synchronization (SLE-63 / SLE-313).
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.LawOfDemeter")
public class InternalLoyaltyStatsService {

  private static final String DEFAULT_SOURCE_TYPE = "UNKNOWN";
  private static final String BENEFIT_PARKING = "PARKING";
  private static final String BENEFIT_TRANSIT = "TRANSIT";
  private static final BigDecimal PARKING_UNIT_COST_EUR = new BigDecimal("2.50");
  private static final BigDecimal TRANSIT_UNIT_COST_EUR = new BigDecimal("1.80");

  private final SpringDataUserPointsTransactionRepository transactionRepository;
  private final SpringDataVfpParkingSessionRepository parkingSessionRepository;
  private final SpringDataVfpTransitTicketRepository transitTicketRepository;

  @Transactional(readOnly = true)
  public List<StoreDailyPointsAggregateDto> getDailyPointsByStore(LocalDate from, LocalDate to) {
    Instant fromInstant = from.atStartOfDay(ZoneOffset.UTC).toInstant();
    Instant toExclusive = to.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();

    List<AnonymizedPointsMovementRow> rows =
        transactionRepository.findAnonymizedMovementsBetween(fromInstant, toExclusive);

    Map<AggregationKey, MutableAccumulator> grouped = new LinkedHashMap<>();
    for (AnonymizedPointsMovementRow row : rows) {
      if (row.storeUid() == null || row.points() == null || row.createdAt() == null) {
        continue;
      }
      LocalDate date = row.createdAt().atOffset(ZoneOffset.UTC).toLocalDate();
      String source = normalizeSourceType(row.sourceType());
      AggregationKey key = createAggregationKey(row.storeUid(), date, source);
      MutableAccumulator acc = grouped.computeIfAbsent(key, ignored -> createAccumulator());
      if (row.type() == PointsTransactionType.EARN) {
        acc.addEarned(row.points());
      } else if (row.type() == PointsTransactionType.REDEEM) {
        acc.addRedeemed(row.points());
      }
    }

    return grouped.entrySet().stream()
        .map(this::toAggregateDto)
        .sorted(
            Comparator.comparing(StoreDailyPointsAggregateDto::metricDate)
                .thenComparing(StoreDailyPointsAggregateDto::storeUid)
                .thenComparing(StoreDailyPointsAggregateDto::sourceType))
        .toList();
  }

  @Transactional(readOnly = true)
  public List<MobilityBenefitDailyAggregateDto> getMobilityBenefits(LocalDate from, LocalDate to) {
    List<MobilityBenefitDailyAggregateDto> results = new ArrayList<>();
    appendMobilityRows(
        results,
        parkingSessionRepository.countDailySessionsBetween(from, to),
        BENEFIT_PARKING,
        PARKING_UNIT_COST_EUR);
    appendMobilityRows(
        results,
        transitTicketRepository.countDailyTicketsBetween(from, to),
        BENEFIT_TRANSIT,
        TRANSIT_UNIT_COST_EUR);
    results.sort(
        Comparator.comparing(MobilityBenefitDailyAggregateDto::metricDate)
            .thenComparing(MobilityBenefitDailyAggregateDto::benefitType));
    return results;
  }

  private void appendMobilityRows(
      List<MobilityBenefitDailyAggregateDto> target,
      List<Object[]> rows,
      String benefitType,
      BigDecimal unitCost) {
    if (rows == null) {
      return;
    }
    for (Object[] row : rows) {
      if (row == null || row.length < 2 || row[0] == null || row[1] == null) {
        continue;
      }
      LocalDate date = (LocalDate) row[0];
      long count = ((Number) row[1]).longValue();
      BigDecimal totalCost =
          unitCost.multiply(BigDecimal.valueOf(count)).setScale(2, RoundingMode.HALF_UP);
      target.add(
          new MobilityBenefitDailyAggregateDto(date, benefitType, count, unitCost, totalCost));
    }
  }

  private AggregationKey createAggregationKey(UUID storeUid, LocalDate date, String source) {
    return new AggregationKey(storeUid, date, source);
  }

  private MutableAccumulator createAccumulator() {
    return new MutableAccumulator();
  }

  private StoreDailyPointsAggregateDto toAggregateDto(
      Map.Entry<AggregationKey, MutableAccumulator> entry) {
    AggregationKey k = entry.getKey();
    MutableAccumulator v = entry.getValue();
    return new StoreDailyPointsAggregateDto(
        k.storeUid(),
        k.metricDate(),
        k.sourceType(),
        v.pointsEarned.setScale(1, RoundingMode.HALF_UP),
        v.pointsRedeemed.setScale(1, RoundingMode.HALF_UP),
        v.earnTxCount,
        v.redeemTxCount);
  }

  private String normalizeSourceType(String raw) {
    if (raw == null || raw.isBlank()) {
      return DEFAULT_SOURCE_TYPE;
    }
    return raw.trim();
  }

  private record AggregationKey(UUID storeUid, LocalDate metricDate, String sourceType) {}

  private static final class MutableAccumulator {
    private BigDecimal pointsEarned = BigDecimal.ZERO;
    private BigDecimal pointsRedeemed = BigDecimal.ZERO;
    private long earnTxCount;
    private long redeemTxCount;

    private void addEarned(BigDecimal pts) {
      this.pointsEarned = this.pointsEarned.add(pts);
      this.earnTxCount++;
    }

    private void addRedeemed(BigDecimal pts) {
      this.pointsRedeemed = this.pointsRedeemed.add(pts);
      this.redeemTxCount++;
    }
  }
}
