package fr.miage.collectivit.loyaltyservice.domain.port.out;

import fr.miage.collectivit.loyaltyservice.domain.model.UserVfpStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Read-only outbound persistence port for promotional campaign segmentation and batch loyalty
 * context lookups (SLE-67 / SLE-345).
 */
public interface LoyaltySegmentsPersistencePort {

  List<String> findActiveVfpUserIds();

  Optional<BigDecimal> findBalanceByUserId(String userId);

  Map<String, BigDecimal> findBalancesByUserIds(Collection<String> userIds);

  Map<String, UserVfpStatus> findVfpStatusesByUserIds(Collection<String> userIds);

  Map<String, List<Instant>> findEarnTransactionTimestampsByUserIdsBetween(
      Collection<String> userIds, Instant from, Instant to);
}
