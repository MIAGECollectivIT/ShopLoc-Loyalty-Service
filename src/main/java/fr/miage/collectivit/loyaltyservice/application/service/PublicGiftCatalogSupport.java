package fr.miage.collectivit.loyaltyservice.application.service;

import fr.miage.collectivit.loyaltyservice.domain.model.CatalogGiftItem;
import fr.miage.collectivit.loyaltyservice.domain.model.GiftCatalogSummary;
import fr.miage.collectivit.loyaltyservice.domain.model.LoyaltyGift;
import fr.miage.collectivit.loyaltyservice.domain.port.in.PublicGiftCatalogCriteria;
import fr.miage.collectivit.loyaltyservice.domain.port.out.StoreVerificationPort;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

/** Stateless helper for enriching, filtering, sorting, and summarizing the public gift catalog. */
final class PublicGiftCatalogSupport {

  private PublicGiftCatalogSupport() {}

  static List<CatalogGiftItem> filterAndSort(
      List<LoyaltyGift> activeGifts,
      PublicGiftCatalogCriteria criteria,
      StoreVerificationPort storeVerificationPort) {
    PublicGiftCatalogCriteria effective =
        criteria != null ? criteria : PublicGiftCatalogCriteria.of(null, null);
    String normalizedQuery = normalizeLower(effective.query());
    String normalizedCategory = normalizeTrim(effective.category());
    Map<UUID, StoreVerificationPort.StoreInfo> storeInfos = new HashMap<>();

    Stream<CatalogGiftItem> stream =
        activeGifts.stream()
            .filter(gift -> matchesPreEnrichmentFilters(gift, effective))
            .map(gift -> enrichGift(gift, storeInfos, storeVerificationPort))
            .filter(item -> matchesCategory(item, normalizedCategory))
            .filter(item -> matchesQuery(item, normalizedQuery));

    Comparator<CatalogGiftItem> comparator = resolveComparator(effective.sort());
    if (comparator != null) {
      stream = stream.sorted(comparator);
    }
    return stream.toList();
  }

  static GiftCatalogSummary summarize(List<CatalogGiftItem> matchingItems, Integer maxPoints) {
    long standardCount = matchingItems.stream().filter(item -> !item.vfpExclusive()).count();
    long vfpCount = matchingItems.stream().filter(CatalogGiftItem::vfpExclusive).count();
    long accessibleCount =
        maxPoints == null
            ? 0
            : matchingItems.stream().filter(item -> isAccessible(item, maxPoints)).count();
    return new GiftCatalogSummary(standardCount, vfpCount, accessibleCount);
  }

  private static boolean matchesPreEnrichmentFilters(
      LoyaltyGift gift, PublicGiftCatalogCriteria criteria) {
    if (criteria.vfpExclusive() != null && gift.isVfpExclusive() != criteria.vfpExclusive()) {
      return false;
    }
    if (criteria.inStockOnly() && (gift.getStock() == null || gift.getStock() <= 0)) {
      return false;
    }
    return criteria.maxPoints() == null
        || (gift.getPointsCost() != null && gift.getPointsCost() <= criteria.maxPoints());
  }

  private static CatalogGiftItem enrichGift(
      LoyaltyGift gift,
      Map<UUID, StoreVerificationPort.StoreInfo> storeInfos,
      StoreVerificationPort storeVerificationPort) {
    StoreVerificationPort.StoreInfo info =
        storeInfos.computeIfAbsent(
            gift.getStoreUid(),
            uid ->
                storeVerificationPort
                    .findStoreInfo(uid)
                    .orElseGet(
                        () ->
                            new StoreVerificationPort.StoreInfo(
                                storeVerificationPort.findStoreName(uid).orElse(null),
                                storeVerificationPort.findStoreCategory(uid).orElse(null))));
    return CatalogGiftItem.of(gift, info.name(), info.category());
  }

  private static boolean matchesCategory(CatalogGiftItem item, String normalizedCategory) {
    return normalizedCategory == null
        || (item.category() != null && item.category().trim().equalsIgnoreCase(normalizedCategory));
  }

  private static boolean matchesQuery(CatalogGiftItem item, String normalizedQuery) {
    if (normalizedQuery == null) {
      return true;
    }
    return containsIgnoreCase(item.name(), normalizedQuery)
        || containsIgnoreCase(item.description(), normalizedQuery)
        || containsIgnoreCase(item.storeName(), normalizedQuery)
        || containsIgnoreCase(item.category(), normalizedQuery);
  }

  private static boolean isAccessible(CatalogGiftItem item, int maxPoints) {
    return item.pointsCost() != null
        && item.pointsCost() <= maxPoints
        && item.stock() != null
        && item.stock() > 0;
  }

  private static boolean containsIgnoreCase(String value, String needleLower) {
    return value != null && value.toLowerCase(Locale.ROOT).contains(needleLower);
  }

  private static String normalizeLower(String value) {
    return (value != null && !value.isBlank()) ? value.trim().toLowerCase(Locale.ROOT) : null;
  }

  private static String normalizeTrim(String value) {
    return (value != null && !value.isBlank()) ? value.trim() : null;
  }

  private static Comparator<CatalogGiftItem> resolveComparator(String sort) {
    String normalized = sort != null ? sort.trim().toLowerCase(Locale.ROOT) : "default";
    return switch (normalized) {
      case "points-asc" ->
          Comparator.comparing(
                  CatalogGiftItem::pointsCost, Comparator.nullsLast(Integer::compareTo))
              .thenComparing(CatalogGiftItem::uid, Comparator.nullsLast(UUID::compareTo));
      case "points-desc" ->
          Comparator.comparing(
                  CatalogGiftItem::pointsCost, Comparator.nullsLast(Comparator.reverseOrder()))
              .thenComparing(CatalogGiftItem::uid, Comparator.nullsLast(UUID::compareTo));
      case "name" ->
          Comparator.comparing(
                  (CatalogGiftItem item) ->
                      item.name() != null ? item.name().toLowerCase(Locale.ROOT) : "")
              .thenComparing(CatalogGiftItem::uid, Comparator.nullsLast(UUID::compareTo));
      default -> null;
    };
  }
}
