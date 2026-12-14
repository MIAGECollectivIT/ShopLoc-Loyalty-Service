package fr.miage.collectivit.loyaltyservice.infrastructure.adapter.in.web;

import fr.miage.collectivit.loyaltyservice.application.service.LoyaltySegmentsService;
import fr.miage.collectivit.loyaltyservice.infrastructure.adapter.in.web.dto.UserCampaignContextDto;
import fr.miage.collectivit.loyaltyservice.security.RequiresRole;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Internal segmentation endpoints consumed by Users Service for promotional campaign audience
 * resolution (SLE-345).
 */
@Validated
@RestController
@RequestMapping("/v1/loyalty/internal/segments")
@RequiredArgsConstructor
@SuppressWarnings("PMD.AvoidDuplicateLiterals")
@Tag(
    name = "Internal Loyalty Segments",
    description = "Résolution de segments d'usagers basés sur le statut et la progression VFP")
public class InternalLoyaltySegmentsController {

  private final LoyaltySegmentsService loyaltySegmentsService;

  @GetMapping("/vfp-members")
  @RequiresRole({"ADMIN", "SERVICE"})
  @Operation(summary = "Lister les identifiants des membres VFP actifs")
  public ResponseEntity<List<String>> getVfpMembers() {
    return ResponseEntity.ok(loyaltySegmentsService.getActiveVfpUserIds());
  }

  @GetMapping("/near-vfp")
  @RequiresRole({"ADMIN", "SERVICE"})
  @Operation(summary = "Lister les usagers proches du seuil de statut VFP")
  public ResponseEntity<List<String>> getNearVfpMembers(
      @RequestParam(defaultValue = "3") int minPurchases) {
    return ResponseEntity.ok(loyaltySegmentsService.getNearVfpUserIds(minPurchases));
  }

  @GetMapping("/user-context/{userId}")
  @RequiresRole({"ADMIN", "SERVICE"})
  @Operation(
      summary = "Récupérer les métriques fidélité & VFP d'un usager pour la personnalisation")
  public ResponseEntity<UserCampaignContextDto> getUserContext(
      @PathVariable @NotBlank String userId) {
    return ResponseEntity.ok(loyaltySegmentsService.getUserCampaignContext(userId));
  }

  @PostMapping("/users-context")
  @RequiresRole({"ADMIN", "SERVICE"})
  @Operation(summary = "Récupérer en lot les métriques fidélité & VFP d'une liste d'usagers")
  public ResponseEntity<Map<String, UserCampaignContextDto>> getUsersContext(
      @RequestBody @NotNull @Size(max = LoyaltySegmentsService.MAX_BATCH_SIZE)
          List<String> userIds) {
    return ResponseEntity.ok(loyaltySegmentsService.getUsersCampaignContext(userIds));
  }
}
