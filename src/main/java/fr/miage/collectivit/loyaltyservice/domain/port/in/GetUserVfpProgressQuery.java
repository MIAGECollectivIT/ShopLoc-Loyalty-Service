package fr.miage.collectivit.loyaltyservice.domain.port.in;

import fr.miage.collectivit.loyaltyservice.domain.model.VfpProgress;

/**
 * Inbound port to retrieve a customer's VFP progression metrics and revocation forecast (SLE-51 /
 * SLE-238).
 */
public interface GetUserVfpProgressQuery {

  VfpProgress getProgress(String userId);

  /**
   * Computes VFP progression strictly in read-only mode without triggering status persistence when
   * no VFP record exists yet.
   */
  default VfpProgress getProgressReadOnly(String userId) {
    return getProgress(userId);
  }
}
