package fr.miage.collectivit.loyaltyservice.domain.port.in;

import fr.miage.collectivit.loyaltyservice.domain.model.CatalogGiftItem;
import fr.miage.collectivit.loyaltyservice.domain.model.GiftCatalogSummary;
import fr.miage.collectivit.loyaltyservice.domain.model.GiftImageResource;
import fr.miage.collectivit.loyaltyservice.domain.model.LoyaltyGift;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Inbound query port for retrieving loyalty gifts. */
public interface GetGiftCatalogQuery {

  List<LoyaltyGift> getGiftsByStore(UUID storeUid, boolean includeInactive);

  LoyaltyGift getGiftByUid(UUID storeUid, UUID giftUid);

  Optional<GiftImageResource> getGiftImage(UUID storeUid, UUID giftUid);

  List<CatalogGiftItem> getPublicCatalog(UUID storeUid, String category);

  default List<CatalogGiftItem> getPublicCatalog(PublicGiftCatalogCriteria criteria) {
    return getPublicCatalog(criteria.storeUid(), criteria.category());
  }

  default GiftCatalogSummary getPublicCatalogSummary(
      UUID storeUid, String category, String query, boolean inStockOnly, Integer maxPoints) {
    return new GiftCatalogSummary(0, 0, 0);
  }
}
