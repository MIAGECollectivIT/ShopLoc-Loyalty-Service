package fr.miage.collectivit.loyaltyservice.infrastructure.adapter.in.web.dto;

/** Loyalty and VFP personalization context for promotional campaign templates (SLE-67). */
public record UserCampaignContextDto(
    int pointsBalance,
    boolean isVfp,
    Long vfpDaysRemaining,
    int vfpRemainingPurchases,
    int vfpMaintainPurchases) {

  public static UserCampaignContextDto empty() {
    return new UserCampaignContextDto(0, false, 0L, 10, 0);
  }
}
