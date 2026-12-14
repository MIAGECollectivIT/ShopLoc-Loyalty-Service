package fr.miage.collectivit.loyaltyservice.infrastructure.adapter.in.web.dto;

import fr.miage.collectivit.loyaltyservice.domain.model.GiftCatalogSummary;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Compteurs du catalogue public de cadeaux fidélité")
public record GiftCatalogSummaryResponse(
    @Schema(description = "Nombre de cadeaux fidélité standards") long standardCount,
    @Schema(description = "Nombre de cadeaux exclusifs VFP") long vfpCount,
    @Schema(description = "Nombre de cadeaux accessibles selon le solde de points fourni")
        long accessibleCount) {

  public static GiftCatalogSummaryResponse fromDomain(GiftCatalogSummary summary) {
    return new GiftCatalogSummaryResponse(
        summary.standardCount(), summary.vfpCount(), summary.accessibleCount());
  }
}
