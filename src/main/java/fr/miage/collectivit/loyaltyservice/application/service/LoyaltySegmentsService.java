package fr.miage.collectivit.loyaltyservice.application.service;

import fr.miage.collectivit.loyaltyservice.domain.model.UserVfpStatus;
import fr.miage.collectivit.loyaltyservice.domain.model.VfpProgress;
import fr.miage.collectivit.loyaltyservice.domain.port.in.GetUserVfpProgressQuery;
import fr.miage.collectivit.loyaltyservice.domain.port.out.LoyaltySegmentsPersistencePort;
import fr.miage.collectivit.loyaltyservice.infrastructure.adapter.in.web.dto.UserCampaignContextDto;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/** Resolves VFP and near-VFP customer segments for promotional campaign targeting (SLE-345). */
@Slf4j
@Service
public class LoyaltySegmentsService {

  public static final int MAX_BATCH_SIZE = 2000;
  private static final int QUERY_CHUNK_SIZE = 500;
  private static final int VFP_WINDOW_DAYS = VfpProgress.SLIDING_WINDOW_DAYS;
  private static final BigDecimal MAX_INT_BD = BigDecimal.valueOf(Integer.MAX_VALUE);

  private final LoyaltySegmentsPersistencePort segmentsPersistencePort;
  private final SalesSegmentsGateway salesSegmentsGateway;
  private final GetUserVfpProgressQuery getUserVfpProgressQuery;
  private final Clock clock;

  @Autowired
  public LoyaltySegmentsService(
      LoyaltySegmentsPersistencePort segmentsPersistencePort,
      SalesSegmentsGateway salesSegmentsGateway,
      GetUserVfpProgressQuery getUserVfpProgressQuery) {
    this(segmentsPersistencePort, salesSegmentsGateway, getUserVfpProgressQuery, Clock.systemUTC());
  }

  public LoyaltySegmentsService(
      LoyaltySegmentsPersistencePort segmentsPersistencePort,
      SalesSegmentsGateway salesSegmentsGateway,
      GetUserVfpProgressQuery getUserVfpProgressQuery,
      Clock clock) {
    this.segmentsPersistencePort = segmentsPersistencePort;
    this.salesSegmentsGateway = salesSegmentsGateway;
    this.getUserVfpProgressQuery = getUserVfpProgressQuery;
    this.clock = clock;
  }

  public List<String> getActiveVfpUserIds() {
    return segmentsPersistencePort.findActiveVfpUserIds();
  }

  public List<String> getNearVfpUserIds(int minPurchases) {
    int safeMin = Math.max(1, Math.min(minPurchases, VfpProgress.VFP_THRESHOLD - 1));
    int maxPurchases = VfpProgress.VFP_THRESHOLD - 1;
    Set<String> activeVfp = new HashSet<>(segmentsPersistencePort.findActiveVfpUserIds());
    List<String> candidates =
        salesSegmentsGateway.getUserIdsWithPurchaseCountBetween(
            VFP_WINDOW_DAYS, safeMin, maxPurchases);
    return candidates.stream()
        .filter(id -> id != null && !activeVfp.contains(id))
        .distinct()
        .toList();
  }

  public UserCampaignContextDto getUserCampaignContext(String userId) {
    if (userId == null || userId.isBlank()) {
      return UserCampaignContextDto.empty();
    }
    String cleanId = userId.trim();
    int pointsBalance = resolvePointsBalance(cleanId);
    VfpProgress progress = resolveVfpProgressReadOnly(cleanId);
    if (progress == null) {
      return new UserCampaignContextDto(pointsBalance, false, 0L, VfpProgress.VFP_THRESHOLD, 0);
    }
    long daysRemaining =
        progress.getDaysRemainingBeforeRevocation() != null
            ? progress.getDaysRemainingBeforeRevocation()
            : 0L;
    return new UserCampaignContextDto(
        pointsBalance,
        progress.isVfp(),
        daysRemaining,
        progress.getRemainingTransactionsToQualify(),
        progress.getRemainingTransactionsToMaintain());
  }

  public Map<String, UserCampaignContextDto> getUsersCampaignContext(List<String> userIds) {
    if (userIds == null || userIds.isEmpty()) {
      return Map.of();
    }

    List<String> normalizedIds = normalizeBatchUserIds(userIds);
    if (normalizedIds.isEmpty()) {
      return Map.of();
    }

    Instant now = clock.instant();
    Instant windowStart = now.minus(Duration.ofDays(VFP_WINDOW_DAYS));
    Map<String, UserCampaignContextDto> result = HashMap.newHashMap(normalizedIds.size());

    for (int start = 0; start < normalizedIds.size(); start += QUERY_CHUNK_SIZE) {
      int end = Math.min(start + QUERY_CHUNK_SIZE, normalizedIds.size());
      List<String> chunk = normalizedIds.subList(start, end);
      populateBatchChunk(chunk, windowStart, now, result);
    }

    return result;
  }

  private void populateBatchChunk(
      List<String> chunk,
      Instant windowStart,
      Instant now,
      Map<String, UserCampaignContextDto> result) {
    Map<String, BigDecimal> balances = segmentsPersistencePort.findBalancesByUserIds(chunk);
    Map<String, UserVfpStatus> vfpStatuses =
        segmentsPersistencePort.findVfpStatusesByUserIds(chunk);
    Map<String, List<Instant>> earnTimestampsByUser =
        segmentsPersistencePort.findEarnTransactionTimestampsByUserIdsBetween(
            chunk, windowStart, now);

    for (String cleanId : chunk) {
      int pointsBalance = toSafeIntBalance(balances.get(cleanId));
      UserVfpStatus vfpStatus = vfpStatuses.get(cleanId);
      boolean isVfp = vfpStatus != null && vfpStatus.isVfp();
      List<Instant> recentTxTimestamps = earnTimestampsByUser.getOrDefault(cleanId, List.of());
      result.put(cleanId, buildBatchUserContext(pointsBalance, isVfp, recentTxTimestamps, now));
    }
  }

  private static UserCampaignContextDto buildBatchUserContext(
      int pointsBalance, boolean isVfp, List<Instant> sortedTimestamps, Instant now) {
    int count = sortedTimestamps.size();
    int remainingToQualify = isVfp ? 0 : Math.max(0, VfpProgress.VFP_THRESHOLD - count);
    if (!isVfp) {
      return new UserCampaignContextDto(pointsBalance, false, 0L, remainingToQualify, 0);
    }
    if (count < VfpProgress.VFP_THRESHOLD) {
      return new UserCampaignContextDto(
          pointsBalance, true, 0L, 0, VfpProgress.VFP_THRESHOLD - count);
    }

    int criticalIndex = count - VfpProgress.VFP_THRESHOLD;
    Instant criticalTimestamp = sortedTimestamps.get(criticalIndex);
    Instant revocationInstant = criticalTimestamp.plus(Duration.ofDays(VFP_WINDOW_DAYS));
    if (!revocationInstant.isAfter(now)) {
      return new UserCampaignContextDto(pointsBalance, true, 0L, 0, 1);
    }

    long daysRemaining = Math.max(0L, Duration.between(now, revocationInstant).toDays());
    int expiringCount = countExpiringTransactions(sortedTimestamps, criticalTimestamp);
    int remainingAfter = count - expiringCount;
    int neededToMaintain = Math.max(1, VfpProgress.VFP_THRESHOLD - remainingAfter);
    return new UserCampaignContextDto(pointsBalance, true, daysRemaining, 0, neededToMaintain);
  }

  private static int countExpiringTransactions(
      List<Instant> sortedTimestamps, Instant criticalTimestamp) {
    int expiringCount = 0;
    for (Instant ts : sortedTimestamps) {
      if (!ts.isAfter(criticalTimestamp)) {
        expiringCount++;
      }
    }
    return expiringCount;
  }

  private static List<String> normalizeBatchUserIds(List<String> userIds) {
    Set<String> uniqueIds = new LinkedHashSet<>();
    for (String userId : userIds) {
      if (uniqueIds.size() >= MAX_BATCH_SIZE) {
        break;
      }
      if (userId != null && !userId.isBlank()) {
        uniqueIds.add(userId.trim());
      }
    }
    return new ArrayList<>(uniqueIds);
  }

  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  private int resolvePointsBalance(String userId) {
    if (segmentsPersistencePort == null) {
      return 0;
    }
    try {
      return segmentsPersistencePort
          .findBalanceByUserId(userId)
          .map(LoyaltySegmentsService::toSafeIntBalance)
          .orElse(0);
    } catch (RuntimeException ex) {
      if (log.isDebugEnabled()) {
        log.debug("Could not resolve points balance for user {}: {}", userId, ex.getMessage());
      }
      return 0;
    }
  }

  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  private VfpProgress resolveVfpProgressReadOnly(String userId) {
    if (getUserVfpProgressQuery == null) {
      return null;
    }
    try {
      return getUserVfpProgressQuery.getProgressReadOnly(userId);
    } catch (RuntimeException ex) {
      if (log.isDebugEnabled()) {
        log.debug("Could not resolve VFP progress for user {}: {}", userId, ex.getMessage());
      }
      return null;
    }
  }

  private static int toSafeIntBalance(BigDecimal balance) {
    if (balance == null || balance.compareTo(BigDecimal.ZERO) <= 0) {
      return 0;
    }
    if (balance.compareTo(MAX_INT_BD) >= 0) {
      return Integer.MAX_VALUE;
    }
    return balance.intValue();
  }
}
