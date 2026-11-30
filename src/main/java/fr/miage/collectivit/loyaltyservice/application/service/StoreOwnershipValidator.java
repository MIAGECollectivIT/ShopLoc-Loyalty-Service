package fr.miage.collectivit.loyaltyservice.application.service;

import fr.miage.collectivit.loyaltyservice.domain.exception.StoreAccessDeniedException;
import fr.miage.collectivit.loyaltyservice.domain.exception.StoreNotFoundException;
import fr.miage.collectivit.loyaltyservice.domain.port.out.StoreVerificationPort;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Shared validator ensuring the caller is an ADMIN or the verified owner of the target store. */
@Component
public class StoreOwnershipValidator {

  private static final String ROLE_ADMIN = "ADMIN";

  private final StoreVerificationPort storeVerificationPort;

  public StoreOwnershipValidator(StoreVerificationPort storeVerificationPort) {
    this.storeVerificationPort = Objects.requireNonNull(storeVerificationPort);
  }

  public void validate(UUID storeUid, UUID callerUserId, String callerRole) {
    validate(storeVerificationPort, storeUid, callerUserId, callerRole);
  }

  public static void validate(
      StoreVerificationPort storeVerificationPort,
      UUID storeUid,
      UUID callerUserId,
      String callerRole) {
    if (ROLE_ADMIN.equalsIgnoreCase(callerRole)) {
      return;
    }
    if (callerUserId == null) {
      throw new StoreAccessDeniedException(
          "Missing user identifier for modifying store " + storeUid);
    }
    UUID ownerUid =
        storeVerificationPort
            .findStoreOwnerUid(storeUid)
            .orElseThrow(() -> new StoreNotFoundException(storeUid));

    if (!ownerUid.equals(callerUserId)) {
      throw new StoreAccessDeniedException(
          "Access denied: you are not the owner of store " + storeUid);
    }
  }
}
