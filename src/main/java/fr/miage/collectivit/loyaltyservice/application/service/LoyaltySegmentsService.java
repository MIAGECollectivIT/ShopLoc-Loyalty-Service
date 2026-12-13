package fr.miage.collectivit.loyaltyservice.application.service;

import fr.miage.collectivit.loyaltyservice.domain.model.UserPointsBalance;
import fr.miage.collectivit.loyaltyservice.domain.model.VfpProgress;
import fr.miage.collectivit.loyaltyservice.domain.port.in.GetUserPointsBalanceQuery;
import fr.miage.collectivit.loyaltyservice.domain.port.in.GetUserVfpProgressQuery;
import fr.miage.collectivit.loyaltyservice.infrastructure.adapter.in.web.dto.UserCampaignContextDto;
import fr.miage.collectivit.loyaltyservice.infrastructure.adapter.out.persistence.repository.SpringDataUserVfpStatusRepository;
import java.util.HashSet;
import java.util.List;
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
    int pointsBalance = 0;
    if (getUserPointsBalanceQuery != null) {
      try {
        UserPointsBalance balance = getUserPointsBalanceQuery.getUserPointsBalance(cleanId);
        if (balance != null && balance.balance() != null) {
          pointsBalance = balance.balance().intValue();
        }
      } catch (Exception ex) {
        log.debug("Could not resolve points balance for user {}: {}", cleanId, ex.getMessage());
      }
    }

    boolean isVfp = false;
    long vfpDaysRemaining = 0L;
    int vfpRemainingPurchases = VfpProgress.VFP_THRESHOLD;
    int vfpMaintainPurchases = 0;
    if (getUserVfpProgressQuery != null) {
      try {
        VfpProgress progress = getUserVfpProgressQuery.getProgress(cleanId);
        if (progress != null) {
          isVfp = progress.isVfp();
          vfpDaysRemaining =
              progress.getDaysRemainingBeforeRevocation() != null
                  ? progress.getDaysRemainingBeforeRevocation()
                  : 0L;
          vfpRemainingPurchases = progress.getRemainingTransactionsToQualify();
          vfpMaintainPurchases = progress.getRemainingTransactionsToMaintain();
        }
      } catch (Exception ex) {
        log.debug("Could not resolve VFP progress for user {}: {}", cleanId, ex.getMessage());
      }
    }

    return new UserCampaignContextDto(
        pointsBalance, isVfp, vfpDaysRemaining, vfpRemainingPurchases, vfpMaintainPurchases);
  }
}
