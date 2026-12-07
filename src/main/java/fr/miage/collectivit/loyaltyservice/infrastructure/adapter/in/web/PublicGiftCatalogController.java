package fr.miage.collectivit.loyaltyservice.infrastructure.adapter.in.web;

import fr.miage.collectivit.loyaltyservice.domain.port.in.GetGiftCatalogQuery;
import fr.miage.collectivit.loyaltyservice.domain.port.in.PublicGiftCatalogCriteria;
import fr.miage.collectivit.loyaltyservice.infrastructure.adapter.in.web.dto.GiftCatalogSummaryResponse;
import fr.miage.collectivit.loyaltyservice.infrastructure.adapter.in.web.dto.GiftResponse;
import fr.miage.collectivit.loyaltyservice.infrastructure.adapter.in.web.dto.PageResponse;
import fr.miage.collectivit.loyaltyservice.security.PublicEndpoint;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Public REST adapter exposing the global active gift catalog for customers (SLE-39 / SLE-223). */
@PublicEndpoint
@Validated
@RestController
@RequestMapping("/v1/loyalty/gifts")
@Tag(
    name = "Public Loyalty Gift Catalog",
    description = "Consultation publique du catalogue global des cadeaux fidélité")
@RequiredArgsConstructor
public class PublicGiftCatalogController {

  private final GetGiftCatalogQuery getGiftCatalogQuery;

  @GetMapping
  @Operation(
      summary = "Consulter le catalogue global des cadeaux actifs",
      description =
          "Retourne la liste publique des cadeaux fidélité actifs avec informations commerçant, filtrable par commerce et catégorie.")
  @ApiResponses(
      value = {@ApiResponse(responseCode = "200", description = "Catalogue des cadeaux récupéré")})
  public ResponseEntity<List<GiftResponse>> getPublicGifts(
      @Parameter(
              description = "Identifiant UUID optionnel d'un commerce partenaire",
              example = "550e8400-e29b-41d4-a716-446655440000")
          @RequestParam(required = false)
          UUID storeUid,
      @Parameter(
              description = "Catégorie optionnelle de commerce ou cadeau",
              example = "Restauration")
          @RequestParam(required = false)
          String category) {
    List<GiftResponse> responses =
        getGiftCatalogQuery.getPublicCatalog(storeUid, category).stream()
            .map(GiftResponse::fromCatalogItem)
            .toList();
    return ResponseEntity.ok(responses);
  }

  @GetMapping("/page")
  @Operation(
      summary = "Consulter le catalogue global des cadeaux actifs (paginé, filtré et trié)",
      description =
          "Retourne une page du catalogue public des cadeaux fidélité actifs, filtrable par commerce, catégorie, exclusivité VFP, recherche, stock et budget points.")
  @ApiResponses(
      value = {@ApiResponse(responseCode = "200", description = "Page des cadeaux récupérée")})
  @SuppressWarnings("PMD.ExcessiveParameterList")
  public ResponseEntity<PageResponse<GiftResponse>> getPublicGiftsPage(
      @Parameter(
              description = "Identifiant UUID optionnel d'un commerce partenaire",
              example = "550e8400-e29b-41d4-a716-446655440000")
          @RequestParam(required = false)
          UUID storeUid,
      @Parameter(
              description = "Catégorie optionnelle de commerce ou cadeau",
              example = "Restauration")
          @RequestParam(required = false)
          String category,
      @Parameter(
              description =
                  "Filtrer par exclusivité VFP (false = cadeaux standards, true = privilèges VFP)",
              example = "false")
          @RequestParam(required = false)
          Boolean vfpExclusive,
      @Parameter(description = "Recherche textuelle sur nom, description, commerce ou catégorie")
          @RequestParam(required = false)
          String query,
      @Parameter(description = "Ne retourner que les cadeaux en stock")
          @RequestParam(required = false, defaultValue = "false")
          boolean inStockOnly,
      @Parameter(description = "Coût maximum en points (pour le filtre Accessibles)")
          @RequestParam(required = false)
          @Min(0)
          Integer maxPoints,
      @Parameter(description = "Tri (default, points-asc, points-desc, name)", example = "default")
          @RequestParam(required = false, defaultValue = "default")
          String sort,
      @Parameter(description = "Numéro de page (0-indexé)", example = "0")
          @RequestParam(required = false, defaultValue = "0")
          @Min(0)
          int page,
      @Parameter(description = "Taille de la page", example = "9")
          @RequestParam(required = false, defaultValue = "20")
          @Min(1)
          @Max(100)
          int size) {
    PublicGiftCatalogCriteria criteria =
        new PublicGiftCatalogCriteria(
            storeUid, category, vfpExclusive, query, inStockOnly, maxPoints, sort);
    List<GiftResponse> responses =
        getGiftCatalogQuery.getPublicCatalog(criteria).stream()
            .map(GiftResponse::fromCatalogItem)
            .toList();
    return ResponseEntity.ok(PageResponse.of(responses, page, size));
  }

  @GetMapping("/summary")
  @Operation(
      summary = "Compteurs du catalogue public (standards, VFP et accessibles)",
      description =
          "Retourne le nombre de cadeaux standards, exclusifs VFP et accessibles selon les filtres courants.")
  @ApiResponses(value = {@ApiResponse(responseCode = "200", description = "Compteurs récupérés")})
  public ResponseEntity<GiftCatalogSummaryResponse> getPublicGiftsSummary(
      @RequestParam(required = false) UUID storeUid,
      @RequestParam(required = false) String category,
      @RequestParam(required = false) String query,
      @RequestParam(required = false, defaultValue = "false") boolean inStockOnly,
      @RequestParam(required = false) @Min(0) Integer maxPoints) {
    return ResponseEntity.ok(
        GiftCatalogSummaryResponse.fromDomain(
            getGiftCatalogQuery.getPublicCatalogSummary(
                storeUid, category, query, inStockOnly, maxPoints)));
  }
}
