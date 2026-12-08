package fr.miage.collectivit.loyaltyservice.domain.port.out;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Outbound port for publishing anonymized gift redemption analytics events (SLE-62). */
public interface GiftRedemptionEventPublisherPort {

  void publishGiftRedemptions(List<GiftRedemptionPayload> redemptions);

  record GiftRedemptionPayload(
      String transactionReference,
      UUID storeUid,
      UUID giftUid,
      String giftName,
      int quantity,
      int unitPointsCost,
      int totalPointsCost,
      String sourceType,
      Instant occurredAt) {}
}

