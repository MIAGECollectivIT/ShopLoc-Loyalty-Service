package fr.miage.collectivit.loyaltyservice.domain.port.in;

import java.util.UUID;

/** Query criteria for filtering and sorting the public loyalty gift catalog. */
public record PublicGiftCatalogCriteria(
    UUID storeUid,
    String category,
    Boolean vfpExclusive,
    String query,
    boolean inStockOnly,
    Integer maxPoints,
    String sort) {

  public static PublicGiftCatalogCriteria of(UUID storeUid, String category) {
    return new PublicGiftCatalogCriteria(storeUid, category, null, null, false, null, "default");
  }
}
