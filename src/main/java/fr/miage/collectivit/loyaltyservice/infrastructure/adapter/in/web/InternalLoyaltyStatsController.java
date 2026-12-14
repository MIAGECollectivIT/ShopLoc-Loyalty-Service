package fr.miage.collectivit.loyaltyservice.infrastructure.adapter.in.web;

import fr.miage.collectivit.loyaltyservice.application.service.InternalLoyaltyStatsService;
import fr.miage.collectivit.loyaltyservice.infrastructure.adapter.in.web.dto.MobilityBenefitDailyAggregateDto;
import fr.miage.collectivit.loyaltyservice.infrastructure.adapter.in.web.dto.StoreDailyPointsAggregateDto;
import fr.miage.collectivit.loyaltyservice.security.RequiresRole;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Internal analytics endpoint exposing strictly anonymized daily loyalty points aggregates per
 * store for Observability Service bootstrap and reconciliation (SLE-63 / SLE-313).
 */
@RestController
@RequestMapping("/v1/loyalty/internal/stats")
@RequiredArgsConstructor
@Tag(
    name = "Internal Loyalty Stats",
    description = "Agrégats anonymisés de points de fidélité pour l'Observability Service")
public class InternalLoyaltyStatsController {

  private static final int DEFAULT_LOOKBACK_DAYS = 365;

  private final InternalLoyaltyStatsService internalLoyaltyStatsService;

  @GetMapping("/points-by-store")
  @RequiresRole({"ADMIN", "SERVICE"})
  @Operation(
      summary = "Récupérer les agrégats journaliers anonymisés de points par commerce",
      description =
          "Retourne les volumes journaliers de points distribués (EARN) et utilisés (REDEEM) "
              + "par commerce et par canal sans aucune donnée personnelle client.")
  public ResponseEntity<List<StoreDailyPointsAggregateDto>> getDailyPointsByStore(
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
    LocalDate effectiveTo = to != null ? to : LocalDate.now(ZoneOffset.UTC);
    LocalDate effectiveFrom = from != null ? from : effectiveTo.minusDays(DEFAULT_LOOKBACK_DAYS);
    if (effectiveFrom.isAfter(effectiveTo)) {
      return ResponseEntity.badRequest().build();
    }
    return ResponseEntity.ok(
        internalLoyaltyStatsService.getDailyPointsByStore(effectiveFrom, effectiveTo));
  }

  @GetMapping("/mobility-benefits")
  @RequiresRole({"ADMIN", "SERVICE"})
  @Operation(
      summary = "Récupérer les agrégats journaliers anonymisés des avantages mobilité VFP",
      description =
          "Retourne les volumes journaliers d'utilisation des avantages stationnement et transport "
              + "en commun sans aucune donnée personnelle client (SLE-64).")
  public ResponseEntity<List<MobilityBenefitDailyAggregateDto>> getMobilityBenefits(
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
    LocalDate effectiveTo = to != null ? to : LocalDate.now(ZoneOffset.UTC);
    LocalDate effectiveFrom = from != null ? from : effectiveTo.minusDays(DEFAULT_LOOKBACK_DAYS);
    if (effectiveFrom.isAfter(effectiveTo)) {
      return ResponseEntity.badRequest().build();
    }
    return ResponseEntity.ok(
        internalLoyaltyStatsService.getMobilityBenefits(effectiveFrom, effectiveTo));
  }
}
