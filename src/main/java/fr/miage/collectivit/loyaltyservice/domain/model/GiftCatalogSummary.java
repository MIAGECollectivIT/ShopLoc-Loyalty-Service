package fr.miage.collectivit.loyaltyservice.domain.model;

/** Lightweight counts for the public loyalty gift catalog tabs and filters. */
public record GiftCatalogSummary(long standardCount, long vfpCount, long accessibleCount) {}
