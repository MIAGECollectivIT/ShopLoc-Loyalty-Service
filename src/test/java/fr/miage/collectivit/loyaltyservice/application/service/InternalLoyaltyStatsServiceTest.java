package fr.miage.collectivit.loyaltyservice.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import fr.miage.collectivit.loyaltyservice.domain.model.PointsTransactionType;
import fr.miage.collectivit.loyaltyservice.infrastructure.adapter.in.web.dto.StoreDailyPointsAggregateDto;
import fr.miage.collectivit.loyaltyservice.infrastructure.adapter.out.persistence.repository.AnonymizedPointsMovementRow;
import fr.miage.collectivit.loyaltyservice.infrastructure.adapter.out.persistence.repository.SpringDataUserPointsTransactionRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("InternalLoyaltyStatsService Tests (SLE-63 / SLE-313)")
class InternalLoyaltyStatsServiceTest {

  private static final UUID STORE_A = UUID.fromString("1fd167dd-5329-4fc5-a089-2c41899e9de2");
  private static final UUID STORE_B = UUID.fromString("e2bc519d-e287-4008-a443-03f2285af31f");

  @Mock private SpringDataUserPointsTransactionRepository transactionRepository;

  @InjectMocks private InternalLoyaltyStatsService service;

  @Test
  @DisplayName("Should aggregate daily EARN and REDEEM points per store and channel without PII")
  void shouldAggregateDailyPointsPerStoreAndChannel() {
    Instant day1Morning = Instant.parse("2026-11-10T09:15:00Z");
    Instant day1Evening = Instant.parse("2026-11-10T18:45:00Z");
    Instant day2 = Instant.parse("2026-11-11T12:00:00Z");

    when(transactionRepository.findAnonymizedMovementsBetween(any(), any()))
        .thenReturn(
            List.of(
                new AnonymizedPointsMovementRow(
                    STORE_A,
                    PointsTransactionType.EARN,
                    "PHYSICAL_PAYMENT",
                    new BigDecimal("12.5"),
                    day1Morning),
                new AnonymizedPointsMovementRow(
                    STORE_A,
                    PointsTransactionType.EARN,
                    "PHYSICAL_PAYMENT",
                    new BigDecimal("7.5"),
                    day1Evening),
                new AnonymizedPointsMovementRow(
                    STORE_A,
                    PointsTransactionType.REDEEM,
                    "PHYSICAL_GIFT",
                    new BigDecimal("10.0"),
                    day1Evening),
                new AnonymizedPointsMovementRow(
                    STORE_B,
                    PointsTransactionType.EARN,
                    "ORDER_CLICK_AND_COLLECT",
                    new BigDecimal("30.0"),
                    day2)));

    List<StoreDailyPointsAggregateDto> result =
        service.getDailyPointsByStore(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30));

    assertThat(result).hasSize(3);

    StoreDailyPointsAggregateDto storeAPhys =
        result.stream()
            .filter(r -> r.storeUid().equals(STORE_A) && r.sourceType().equals("PHYSICAL_PAYMENT"))
            .findFirst()
            .orElseThrow();
    assertThat(storeAPhys.metricDate()).isEqualTo(LocalDate.of(2026, 11, 10));
    assertThat(storeAPhys.pointsEarned()).isEqualByComparingTo("20.0");
    assertThat(storeAPhys.pointsRedeemed()).isEqualByComparingTo("0.0");
    assertThat(storeAPhys.earnTransactionCount()).isEqualTo(2L);
    assertThat(storeAPhys.redeemTransactionCount()).isEqualTo(0L);

    StoreDailyPointsAggregateDto storeAGift =
        result.stream()
            .filter(r -> r.storeUid().equals(STORE_A) && r.sourceType().equals("PHYSICAL_GIFT"))
            .findFirst()
            .orElseThrow();
    assertThat(storeAGift.pointsRedeemed()).isEqualByComparingTo("10.0");
    assertThat(storeAGift.redeemTransactionCount()).isEqualTo(1L);
  }
}
