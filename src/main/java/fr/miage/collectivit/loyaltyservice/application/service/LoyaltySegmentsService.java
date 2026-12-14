package fr.miage.collectivit.loyaltyservice.application.service;

import fr.miage.collectivit.loyaltyservice.domain.model.UserPointsBalance;
import fr.miage.collectivit.loyaltyservice.domain.model.VfpProgress;
import fr.miage.collectivit.loyaltyservice.domain.port.in.GetUserPointsBalanceQuery;
import fr.miage.collectivit.loyaltyservice.domain.port.in.GetUserVfpProgressQuery;
import fr.miage.collectivit.loyaltyservice.infrastructure.adapter.in.web.dto.UserCampaignContextDto;
import fr.miage.collectivit.loyaltyservice.infrastructure.adapter.out.persistence.repository.SpringDataUserVfpStatusRepository;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Resolves VFP and near-VFP customer segments for promotional campaign targeting (SLE-345). */
@Slf4j
@Service
public class LoyaltySegmentsService {

  private static final int VFP_WINDOW_DAYS = 15;
  private static final int MAX_BATCH_SIZE = 2000;

  private final SpringDataUserVfpStatusRepository vfpStatusRepository;
  private final SalesSegmentsGateway salesSegmentsGateway;
  private final GetUserPointsBalanceQuery getUserPointsBalanceQuery;
  private final GetUserVfpProgressQuery getUserVfpProgressQuery;

  public LoyaltySegmentsService(
      SpringDataUserVfpStatusRepository vfpStatusRepository,
      SalesSegmentsGateway salesSegmentsGateway) {
    this(vfpStatusRepository, salesSegmentsGateway, null, null);
  }

  @Autowired
  public LoyaltySegmentsService(
      SpringDataUserVfpStatusRepository vfpStatusRepository,
      SalesSegmentsGateway salesSegmentsGateway,
      GetUserPointsBalanceQuery getUserPointsBalanceQuery,
      GetUserVfpProgressQuery getUserVfpProgressQuery) {
    this.vfpStatusRepository = vfpStatusRepository;
    this.salesSegmentsGateway = salesSegmentsGateway;
    this.getUserPointsBalanceQuery = getUserPointsBalanceQuery;
    this.getUserVfpProgressQuery = getUserVfpProgressQuery;
  }

  @Transactional(readOnly = true)
  public List<String> getActiveVfpUserIds() {
    return vfpStatusRepository.findActiveVfpUserIds();
  }

  @Transactional(readOnly = true)
  public List<String> getNearVfpUserIds(int minPurchases) {
    int safeMin = Math.max(1, Math.min(minPurchases, VfpProgress.VFP_THRESHOLD - 1));
    int maxPurchases = VfpProgress.VFP_THRESHOLD - 1;
    Set<String> activeVfp = new HashSet<>(vfpStatusRepository.findActiveVfpUserIds());
    List<String> candidates =
        salesSegmentsGateway.getUserIdsWithPurchaseCountBetween(
            VFP_WINDOW_DAYS, safeMin, maxPurchases);
    return candidates.stream()
        .filter(id -> id != null && !activeVfp.contains(id))
        .distinct()
        .toList();
  }

  @Transactional(readOnly = true)
  public UserCampaignContextDto getUserCampaignContext(String userId) {
    if (userId == null || userId.isBlank()) {
      return UserCampaignContextDto.empty();
    }
    String cleanId = userId.trim();
    int pointsBalance = resolvePointsBalance(cleanId);
    VfpProgress progress = resolveVfpProgress(cleanId);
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

  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  private int resolvePointsBalance(String userId) {
    if (getUserPointsBalanceQuery == null) {
      return 0;
    }
    try {
      UserPointsBalance balance = getUserPointsBalanceQuery.getUserPointsBalance(userId);
      return balance != null && balance.balance() != null ? balance.balance().intValue() : 0;
    } catch (RuntimeException ex) {
      if (log.isDebugEnabled()) {
        log.debug("Could not resolve points balance for user {}: {}", userId, ex.getMessage());
      }
      return 0;
    }
  }

  @SuppressWarnings("PMD.AvoidCatchingGenericException")
  private VfpProgress resolveVfpProgress(String userId) {
    if (getUserVfpProgressQuery == null) {
      return null;
    }
    try {
      return getUserVfpProgressQuery.getProgress(userId);
    } catch (RuntimeException ex) {
      if (log.isDebugEnabled()) {
        log.debug("Could not resolve VFP progress for user {}: {}", userId, ex.getMessage());
      }
      return null;
    }
  }

  @Transactional(readOnly = true)
  public Map<String, UserCampaignContextDto> getUsersCampaignContext(List<String> userIds) {
    if (userIds == null || userIds.isEmpty()) {
      return Map.of();
    }
    Map<String, UserCampaignContextDto> result = new HashMap<>();
    int processed = 0;
    for (String userId : userIds) {
      if (processed >= MAX_BATCH_SIZE) {
        break;
      }
      if (userId != null && !userId.isBlank()) {
        String cleanId = userId.trim();
        if (!result.containsKey(cleanId)) {
          result.put(cleanId, getUserCampaignContext(cleanId));
          processed++;
        }
      }
    }
    return result;
  }
}
