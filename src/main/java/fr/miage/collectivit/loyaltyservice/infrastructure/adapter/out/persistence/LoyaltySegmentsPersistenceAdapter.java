package fr.miage.collectivit.loyaltyservice.infrastructure.adapter.out.persistence;

import fr.miage.collectivit.loyaltyservice.domain.model.PointsTransactionType;
import fr.miage.collectivit.loyaltyservice.domain.model.UserVfpStatus;
import fr.miage.collectivit.loyaltyservice.domain.port.out.LoyaltySegmentsPersistencePort;
import fr.miage.collectivit.loyaltyservice.infrastructure.adapter.out.persistence.entity.UserPointsAccountJpaEntity;
import fr.miage.collectivit.loyaltyservice.infrastructure.adapter.out.persistence.entity.UserVfpStatusJpaEntity;
import fr.miage.collectivit.loyaltyservice.infrastructure.adapter.out.persistence.mapper.UserVfpMapper;
import fr.miage.collectivit.loyaltyservice.infrastructure.adapter.out.persistence.repository.SpringDataUserPointsAccountRepository;
import fr.miage.collectivit.loyaltyservice.infrastructure.adapter.out.persistence.repository.SpringDataUserPointsTransactionRepository;
import fr.miage.collectivit.loyaltyservice.infrastructure.adapter.out.persistence.repository.SpringDataUserVfpStatusRepository;
import fr.miage.collectivit.loyaltyservice.infrastructure.adapter.out.persistence.repository.UserTransactionTimestampRow;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Strictly read-only JPA adapter backing batch campaign segmentation queries without loading full
 * transaction histories or triggering write side effects.
 */
@Component
@RequiredArgsConstructor
public class LoyaltySegmentsPersistenceAdapter implements LoyaltySegmentsPersistencePort {

  private final SpringDataUserPointsAccountRepository accountRepository;
  private final SpringDataUserPointsTransactionRepository transactionRepository;
  private final SpringDataUserVfpStatusRepository vfpStatusRepository;
  private final UserVfpMapper userVfpMapper;

  @Override
  @Transactional(readOnly = true)
  public List<String> findActiveVfpUserIds() {
    return vfpStatusRepository.findActiveVfpUserIds();
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<BigDecimal> findBalanceByUserId(String userId) {
    if (userId == null || userId.isBlank()) {
      return Optional.empty();
    }
    return accountRepository
        .findByUserId(userId.trim())
        .map(UserPointsAccountJpaEntity::getBalance);
  }

  @Override
  @Transactional(readOnly = true)
  public Map<String, BigDecimal> findBalancesByUserIds(Collection<String> userIds) {
    if (userIds == null || userIds.isEmpty()) {
      return Map.of();
    }
    List<UserPointsAccountJpaEntity> accounts = accountRepository.findByUserIdIn(userIds);
    Map<String, BigDecimal> balances = HashMap.newHashMap(accounts.size());
    for (UserPointsAccountJpaEntity account : accounts) {
      if (account.getUserId() != null && account.getBalance() != null) {
        balances.put(account.getUserId(), account.getBalance());
      }
    }
    return balances;
  }

  @Override
  @Transactional(readOnly = true)
  public Map<String, UserVfpStatus> findVfpStatusesByUserIds(Collection<String> userIds) {
    if (userIds == null || userIds.isEmpty()) {
      return Map.of();
    }
    List<UserVfpStatusJpaEntity> entities = vfpStatusRepository.findAllById(userIds);
    Map<String, UserVfpStatus> statuses = HashMap.newHashMap(entities.size());
    for (UserVfpStatusJpaEntity entity : entities) {
      UserVfpStatus domain = userVfpMapper.toDomain(entity);
      statuses.put(domain.getUserId(), domain);
    }
    return statuses;
  }

  @Override
  @Transactional(readOnly = true)
  public Map<String, List<Instant>> findEarnTransactionTimestampsByUserIdsBetween(
      Collection<String> userIds, Instant from, Instant to) {
    if (userIds == null || userIds.isEmpty() || from == null || to == null) {
      return Map.of();
    }
    List<UserTransactionTimestampRow> rows =
        transactionRepository.findTransactionTimestampsByUserIdsAndTypeBetween(
            userIds, PointsTransactionType.EARN, from, to);
    return rows.stream()
        .filter(row -> row.userId() != null && row.createdAt() != null)
        .collect(
            Collectors.groupingBy(
                UserTransactionTimestampRow::userId,
                Collectors.mapping(UserTransactionTimestampRow::createdAt, Collectors.toList())));
  }
}
