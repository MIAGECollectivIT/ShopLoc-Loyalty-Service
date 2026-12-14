package fr.miage.collectivit.loyaltyservice.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import fr.miage.collectivit.loyaltyservice.domain.model.UserVfpStatus;
import fr.miage.collectivit.loyaltyservice.domain.model.VfpProgress;
import fr.miage.collectivit.loyaltyservice.domain.port.in.GetUserVfpProgressQuery;
import fr.miage.collectivit.loyaltyservice.domain.port.out.LoyaltySegmentsPersistencePort;
import fr.miage.collectivit.loyaltyservice.infrastructure.adapter.in.web.dto.UserCampaignContextDto;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class LoyaltySegmentsServiceTest {

  private static final Instant FIXED_NOW = Instant.parse("2026-12-14T10:00:00Z");

  @Mock private LoyaltySegmentsPersistencePort segmentsPersistencePort;
  @Mock private SalesSegmentsGateway salesSegmentsGateway;
  @Mock private GetUserVfpProgressQuery getUserVfpProgressQuery;

  private LoyaltySegmentsService loyaltySegmentsService;

  @BeforeEach
  void setUp() {
    loyaltySegmentsService =
        new LoyaltySegmentsService(
            segmentsPersistencePort,
            salesSegmentsGateway,
            getUserVfpProgressQuery,
            Clock.fixed(FIXED_NOW, ZoneOffset.UTC));
  }

  @Test
  void shouldReturnActiveVfpUserIds() {
    when(segmentsPersistencePort.findActiveVfpUserIds()).thenReturn(List.of("vfp-1", "vfp-2"));

    List<String> result = loyaltySegmentsService.getActiveVfpUserIds();

    assertThat(result).containsExactly("vfp-1", "vfp-2");
  }

  @Test
  void shouldReturnNearVfpUserIdsExcludingActiveVfpMembers() {
    when(segmentsPersistencePort.findActiveVfpUserIds()).thenReturn(List.of("vfp-1"));
    when(salesSegmentsGateway.getUserIdsWithPurchaseCountBetween(15, 3, 9))
        .thenReturn(List.of("vfp-1", "near-1", "near-2"));

    List<String> result = loyaltySegmentsService.getNearVfpUserIds(3);

    assertThat(result).containsExactly("near-1", "near-2");
  }

  @Test
  void shouldResolveSingleUserCampaignContextReadOnlyWithoutLoadingTransactionHistory() {
    when(segmentsPersistencePort.findBalanceByUserId("user-1"))
        .thenReturn(Optional.of(new BigDecimal("245.5")));
    when(getUserVfpProgressQuery.getProgressReadOnly("user-1"))
        .thenReturn(
            VfpProgress.builder()
                .userId("user-1")
                .isVfp(true)
                .currentTransactionCount(10)
                .threshold(VfpProgress.VFP_THRESHOLD)
                .daysRemainingBeforeRevocation(7L)
                .remainingTransactionsToQualify(0)
                .remainingTransactionsToMaintain(2)
                .windowStart(FIXED_NOW.minus(Duration.ofDays(VfpProgress.SLIDING_WINDOW_DAYS)))
                .windowEnd(FIXED_NOW)
                .evaluatedAt(FIXED_NOW)
                .build());

    UserCampaignContextDto context = loyaltySegmentsService.getUserCampaignContext(" user-1 ");

    assertThat(context.pointsBalance()).isEqualTo(245);
    assertThat(context.isVfp()).isTrue();
    assertThat(context.vfpDaysRemaining()).isEqualTo(7L);
    assertThat(context.vfpRemainingPurchases()).isZero();
    assertThat(context.vfpMaintainPurchases()).isEqualTo(2);

    verify(getUserVfpProgressQuery).getProgressReadOnly("user-1");
    verify(getUserVfpProgressQuery, never()).getProgress(any());
  }

  @Test
  void shouldResolveBatchUsersCampaignContextInBulkWithoutHttpCallsOrWrites() {
    Instant windowStart = FIXED_NOW.minus(Duration.ofDays(VfpProgress.SLIDING_WINDOW_DAYS));
    List<Instant> vfpTransactions =
        IntStream.range(0, 10).mapToObj(i -> FIXED_NOW.minus(Duration.ofDays(10 - i))).toList();
    List<Instant> nonVfpTransactions =
        List.of(FIXED_NOW.minus(Duration.ofDays(4)), FIXED_NOW.minus(Duration.ofDays(1)));

    when(segmentsPersistencePort.findBalancesByUserIds(List.of("vfp-1", "std-1", "unknown-1")))
        .thenReturn(
            Map.of(
                "vfp-1", new BigDecimal("500.0"),
                "std-1", new BigDecimal("80.0")));
    when(segmentsPersistencePort.findVfpStatusesByUserIds(List.of("vfp-1", "std-1", "unknown-1")))
        .thenReturn(
            Map.of(
                "vfp-1", new UserVfpStatus("vfp-1", true, FIXED_NOW, null, FIXED_NOW),
                "std-1", new UserVfpStatus("std-1", false, null, null, FIXED_NOW)));
    when(segmentsPersistencePort.findEarnTransactionTimestampsByUserIdsBetween(
            List.of("vfp-1", "std-1", "unknown-1"), windowStart, FIXED_NOW))
        .thenReturn(
            Map.of(
                "vfp-1", vfpTransactions,
                "std-1", nonVfpTransactions));

    Map<String, UserCampaignContextDto> contexts =
        loyaltySegmentsService.getUsersCampaignContext(
            List.of(" vfp-1 ", "std-1", "vfp-1", " ", "unknown-1"));

    assertThat(contexts).containsOnlyKeys("vfp-1", "std-1", "unknown-1");

    UserCampaignContextDto vfpCtx = contexts.get("vfp-1");
    assertThat(vfpCtx.pointsBalance()).isEqualTo(500);
    assertThat(vfpCtx.isVfp()).isTrue();
    assertThat(vfpCtx.vfpDaysRemaining()).isEqualTo(5L);
    assertThat(vfpCtx.vfpRemainingPurchases()).isZero();
    assertThat(vfpCtx.vfpMaintainPurchases()).isEqualTo(1);

    UserCampaignContextDto stdCtx = contexts.get("std-1");
    assertThat(stdCtx.pointsBalance()).isEqualTo(80);
    assertThat(stdCtx.isVfp()).isFalse();
    assertThat(stdCtx.vfpDaysRemaining()).isZero();
    assertThat(stdCtx.vfpRemainingPurchases()).isEqualTo(8);
    assertThat(stdCtx.vfpMaintainPurchases()).isZero();

    UserCampaignContextDto unknownCtx = contexts.get("unknown-1");
    assertThat(unknownCtx).isEqualTo(UserCampaignContextDto.empty());

    verifyNoInteractions(getUserVfpProgressQuery);
    verifyNoInteractions(salesSegmentsGateway);
  }

  @Test
  void shouldChunkLargeBatchesAndEnforceMaxBatchSize() {
    List<String> ids = new ArrayList<>();
    for (int i = 0; i < 2050; i++) {
      ids.add("user-" + i);
    }

    when(segmentsPersistencePort.findBalancesByUserIds(anyCollection())).thenReturn(Map.of());
    when(segmentsPersistencePort.findVfpStatusesByUserIds(anyCollection())).thenReturn(Map.of());
    when(segmentsPersistencePort.findEarnTransactionTimestampsByUserIdsBetween(
            anyCollection(), any(), any()))
        .thenReturn(Map.of());

    Map<String, UserCampaignContextDto> result =
        loyaltySegmentsService.getUsersCampaignContext(ids);

    assertThat(result).hasSize(LoyaltySegmentsService.MAX_BATCH_SIZE);
    verify(segmentsPersistencePort, times(4)).findBalancesByUserIds(anyCollection());
    verify(segmentsPersistencePort, times(4)).findVfpStatusesByUserIds(anyCollection());
    verify(segmentsPersistencePort, times(4))
        .findEarnTransactionTimestampsByUserIdsBetween(
            anyCollection(), eq(FIXED_NOW.minus(Duration.ofDays(15))), eq(FIXED_NOW));
    verifyNoInteractions(getUserVfpProgressQuery);
  }
}
