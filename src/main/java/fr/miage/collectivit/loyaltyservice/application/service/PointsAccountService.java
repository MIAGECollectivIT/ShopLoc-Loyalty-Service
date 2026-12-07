package fr.miage.collectivit.loyaltyservice.application.service;

import fr.miage.collectivit.loyaltyservice.domain.exception.MerchantLoyaltyRateNotFoundException;
import fr.miage.collectivit.loyaltyservice.domain.model.MerchantLoyaltyRate;
import fr.miage.collectivit.loyaltyservice.domain.model.PointsTransaction;
import fr.miage.collectivit.loyaltyservice.domain.model.PointsTransactionType;
import fr.miage.collectivit.loyaltyservice.domain.model.UserPointsAccount;
import fr.miage.collectivit.loyaltyservice.domain.port.in.ConfigureMerchantLoyaltyRateUseCase;
import fr.miage.collectivit.loyaltyservice.domain.port.in.GetMerchantLoyaltyRateQuery;
import fr.miage.collectivit.loyaltyservice.domain.port.in.ProcessOrderPaidLoyaltyUseCase;
import fr.miage.collectivit.loyaltyservice.domain.port.in.ProcessPhysicalPaymentLoyaltyUseCase;
import fr.miage.collectivit.loyaltyservice.domain.port.out.MerchantLoyaltyRatePersistencePort;
import fr.miage.collectivit.loyaltyservice.domain.port.out.StoreVerificationPort;
import fr.miage.collectivit.loyaltyservice.domain.port.out.UserPointsPersistencePort;
import fr.miage.collectivit.loyaltyservice.infrastructure.adapter.in.kafka.dto.OrderPaidKafkaEvent;
import fr.miage.collectivit.loyaltyservice.infrastructure.adapter.in.kafka.dto.PhysicalPaymentCompletedEvent;
import fr.miage.collectivit.loyaltyservice.infrastructure.adapter.in.kafka.dto.StoreOrderBreakdown;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Application service orchestrating loyalty account and merchant rate use cases
 * (PointsAccountService component prescribed by the architecture model).
 */
@Slf4j
@Service
@SuppressWarnings({
  "PMD.GodClass",
  "PMD.TooManyMethods",
  "PMD.ExcessiveImports",
  "PMD.CouplingBetweenObjects",
  "PMD.CyclomaticComplexity"
})
public class PointsAccountService
    implements ConfigureMerchantLoyaltyRateUseCase,
        GetMerchantLoyaltyRateQuery,
        ProcessPhysicalPaymentLoyaltyUseCase,
        ProcessOrderPaidLoyaltyUseCase {

  private static final BigDecimal DEFAULT_EURO_AMOUNT = new BigDecimal("1.00");
  private static final BigDecimal DEFAULT_POINTS_REWARD = new BigDecimal("1.0");

  private final MerchantLoyaltyRatePersistencePort persistencePort;
  private final StoreVerificationPort storeVerificationPort;
  private final UserPointsPersistencePort userPointsPersistencePort;
  private final TransactionTemplate transactionTemplate;

  @Autowired(required = false)
  private LoyaltyPointsHoldService loyaltyPointsHoldService;

  @Autowired
  public PointsAccountService(
      MerchantLoyaltyRatePersistencePort persistencePort,
      StoreVerificationPort storeVerificationPort,
      UserPointsPersistencePort userPointsPersistencePort,
      TransactionTemplate transactionTemplate) {
    this.persistencePort = persistencePort;
    this.storeVerificationPort = storeVerificationPort;
    this.userPointsPersistencePort = userPointsPersistencePort;
    this.transactionTemplate = transactionTemplate;
  }

  @Override
  public MerchantLoyaltyRate configureRate(
      UUID storeUid,
      BigDecimal euroAmount,
      BigDecimal pointsReward,
      UUID callerUserId,
      String callerRole) {
    // Phase 1: External validation (out-of-transaction to avoid holding DB connections during
    // network I/O)
    validateStoreOwnership(storeUid, callerUserId, callerRole);

    // Phase 2: Transactional read/write persistence with concurrency recovery
    return executeInTransaction(() -> persistRate(storeUid, euroAmount, pointsReward));
  }

  private <T> T executeInTransaction(Supplier<T> action) {
    if (transactionTemplate != null) {
      return transactionTemplate.execute(status -> action.get());
    }
    return action.get();
  }

  private MerchantLoyaltyRate persistRate(
      UUID storeUid, BigDecimal euroAmount, BigDecimal pointsReward) {
    try {
      return persistencePort
          .findByStoreUid(storeUid)
          .map(
              existing -> {
                existing.updateRates(euroAmount, pointsReward);
                return persistencePort.save(existing);
              })
          .orElseGet(
              () -> {
                MerchantLoyaltyRate newRate =
                    new MerchantLoyaltyRate(storeUid, euroAmount, pointsReward);
                return persistencePort.save(newRate);
              });
    } catch (DataIntegrityViolationException ex) {
      // Concurrency recovery: another transaction concurrently created the rate for this store
      return persistencePort
          .findByStoreUid(storeUid)
          .map(
              existing -> {
                existing.updateRates(euroAmount, pointsReward);
                return persistencePort.save(existing);
              })
          .orElseThrow(() -> ex);
    }
  }

  @Override
  @Transactional(readOnly = true)
  public MerchantLoyaltyRate getRateByStoreUid(UUID storeUid) {
    return persistencePort
        .findByStoreUid(storeUid)
        .orElseThrow(() -> new MerchantLoyaltyRateNotFoundException(storeUid));
  }

  private void validateStoreOwnership(UUID storeUid, UUID callerUserId, String callerRole) {
    StoreOwnershipValidator.validate(storeVerificationPort, storeUid, callerUserId, callerRole);
  }

  @Override
  public void processPhysicalPayment(PhysicalPaymentCompletedEvent event) {
    if (event == null || !hasText(event.transactionReference())) {
      return;
    }

    String txRef = event.transactionReference().trim();
    // Resolve store name via HTTP outside the DB transaction to avoid holding pessimistic locks
    String storeName = resolveStoreName(event.storeUid());

    executeInTransaction(
        () -> {
          if (isTransactionAlreadyProcessed(txRef)) {
            return null;
          }

          MerchantLoyaltyRate rate = resolveStoreRate(event.storeUid());
          BigDecimal pointsEarned =
              calculatePoints(event.amount(), rate.getEuroAmount(), rate.getPointsReward());

          String customerId = hasText(event.customerId()) ? event.customerId().trim() : null;
          String clientCode = hasText(event.clientCode()) ? event.clientCode().trim() : null;
          Optional<UserPointsAccount> existingAccountOpt =
              findExistingAccount(customerId, clientCode);

          Instant now = event.timestamp() != null ? event.timestamp() : Instant.now();
          UserPointsAccount accountToSave =
              buildAccountToSave(existingAccountOpt, customerId, clientCode, pointsEarned, now);

          if (userPointsPersistencePort != null) {
            UserPointsAccount savedAccount = userPointsPersistencePort.saveAccount(accountToSave);
            recordPointsCredit(
                savedAccount, event, rate, pointsEarned, accountToSave.balance(), storeName, now);
          }
          return null;
        });
  }

  @Override
  public void processOrderPaid(OrderPaidKafkaEvent event) {
    if (event == null || !hasText(event.orderReference())) {
      return;
    }

    String orderRef = event.orderReference().trim();
    if (hasGiftPoints(event) && loyaltyPointsHoldService != null) {
      loyaltyPointsHoldService.commitHold(event);
    }

    java.util.Map<UUID, String> resolvedStoreNames = resolveOrderStoreNames(event);

    executeInTransaction(
        () -> {
          if (isOrderAlreadyProcessed(orderRef, event)) {
            return null;
          }

          java.util.List<StoreEarnedPoints> perStorePoints = computePerStorePoints(event);
          BigDecimal totalPointsEarned =
              perStorePoints.stream()
                  .map(StoreEarnedPoints::points)
                  .reduce(BigDecimal.ZERO.setScale(1, RoundingMode.HALF_UP), BigDecimal::add);
          if (totalPointsEarned.compareTo(BigDecimal.ZERO) <= 0) {
            return null;
          }

          creditOrderPaidPoints(event, perStorePoints, totalPointsEarned, resolvedStoreNames);
          return null;
        });
  }

  private boolean isOrderAlreadyProcessed(String orderRef, OrderPaidKafkaEvent event) {
    if (isTransactionAlreadyProcessed(orderRef)) {
      return true;
    }
    if (event.stores() == null || event.stores().size() < MIN_BATCH_RATE_QUERY_SIZE) {
      return false;
    }
    return event.stores().stream()
        .filter(b -> b != null && b.storeUid() != null)
        .map(b -> buildSplitTransactionReference(orderRef, b.storeUid()))
        .anyMatch(this::isTransactionAlreadyProcessed);
  }

  private java.util.Map<UUID, String> resolveOrderStoreNames(OrderPaidKafkaEvent event) {
    java.util.Map<UUID, String> names = new java.util.HashMap<>();
    if (event.stores() == null) {
      return names;
    }
    for (StoreOrderBreakdown store : event.stores()) {
      if (store != null && store.storeUid() != null) {
        String name =
            hasText(store.storeName()) ? store.storeName() : resolveStoreName(store.storeUid());
        names.put(store.storeUid(), name);
      }
    }
    return names;
  }

  private static final int MIN_BATCH_RATE_QUERY_SIZE = 2;
  private static final int MAX_TX_REF_LENGTH = 64;
  private static final int SHORT_UUID_PREFIX_LENGTH = 8;

  private java.util.List<StoreEarnedPoints> computePerStorePoints(OrderPaidKafkaEvent event) {
    if (event.stores() != null && !event.stores().isEmpty()) {
      return computeStoresBreakdownPerStore(event);
    }
    if (event.totalAmount() != null) {
      BigDecimal pts =
          calculatePoints(event.totalAmount(), DEFAULT_EURO_AMOUNT, DEFAULT_POINTS_REWARD);
      if (pts.compareTo(BigDecimal.ZERO) > 0) {
        return java.util.List.of(new StoreEarnedPoints(null, "Commande Click & Collect", pts));
      }
    }
    return java.util.List.of();
  }

  private boolean hasGiftPoints(OrderPaidKafkaEvent event) {
    return (event.totalPointsCost() != null && event.totalPointsCost() > 0)
        || (event.gifts() != null && !event.gifts().isEmpty());
  }

  private java.util.List<StoreEarnedPoints> computeStoresBreakdownPerStore(
      OrderPaidKafkaEvent event) {
    java.util.Map<UUID, MerchantLoyaltyRate> batchRates = loadBatchRates(event.stores());
    java.util.Map<UUID, BigDecimal> pointsByStore = new java.util.LinkedHashMap<>();
    java.util.Map<UUID, String> namesByStore = new java.util.HashMap<>();

    for (StoreOrderBreakdown store : event.stores()) {
      accumulateStoreBreakdown(store, batchRates, pointsByStore, namesByStore);
    }

    return pointsByStore.entrySet().stream()
        .map(e -> new StoreEarnedPoints(e.getKey(), namesByStore.get(e.getKey()), e.getValue()))
        .toList();
  }

  private java.util.Map<UUID, MerchantLoyaltyRate> loadBatchRates(
      java.util.List<StoreOrderBreakdown> stores) {
    java.util.List<UUID> storeUids =
        stores.stream()
            .filter(s -> s != null && s.storeUid() != null)
            .map(StoreOrderBreakdown::storeUid)
            .distinct()
            .toList();
    java.util.Map<UUID, MerchantLoyaltyRate> batchRates = new java.util.HashMap<>();
    if (storeUids.size() >= MIN_BATCH_RATE_QUERY_SIZE) {
      for (MerchantLoyaltyRate r : persistencePort.findByStoreUidIn(storeUids)) {
        batchRates.put(r.getStoreUid(), r);
      }
    }
    return batchRates;
  }

  private void accumulateStoreBreakdown(
      StoreOrderBreakdown store,
      java.util.Map<UUID, MerchantLoyaltyRate> batchRates,
      java.util.Map<UUID, BigDecimal> pointsByStore,
      java.util.Map<UUID, String> namesByStore) {
    if (store == null || store.storeUid() == null || store.amount() == null) {
      return;
    }
    MerchantLoyaltyRate rate =
        batchRates.getOrDefault(store.storeUid(), resolveStoreRate(store.storeUid()));
    BigDecimal points =
        calculatePoints(store.amount(), rate.getEuroAmount(), rate.getPointsReward());
    if (points.compareTo(BigDecimal.ZERO) <= 0) {
      return;
    }
    pointsByStore.merge(store.storeUid(), points, BigDecimal::add);
    if (hasText(store.storeName())) {
      namesByStore.putIfAbsent(store.storeUid(), store.storeName());
    }
  }

  private void creditOrderPaidPoints(
      OrderPaidKafkaEvent event,
      java.util.List<StoreEarnedPoints> perStorePoints,
      BigDecimal totalPointsEarned,
      java.util.Map<UUID, String> resolvedStoreNames) {
    String customerId = hasText(event.customerId()) ? event.customerId().trim() : null;
    String clientCode = hasText(event.clientCode()) ? event.clientCode().trim() : null;
    Optional<UserPointsAccount> existingAccountOpt = findExistingAccount(customerId, clientCode);

    BigDecimal previousBalance =
        existingAccountOpt
            .map(UserPointsAccount::balance)
            .orElse(BigDecimal.ZERO.setScale(1, RoundingMode.HALF_UP));

    Instant now = event.timestamp() != null ? event.timestamp() : Instant.now();
    UserPointsAccount accountToSave =
        buildAccountToSave(existingAccountOpt, customerId, clientCode, totalPointsEarned, now);

    if (userPointsPersistencePort != null) {
      UserPointsAccount savedAccount = userPointsPersistencePort.saveAccount(accountToSave);
      recordOrderPaidPointsCredits(
          savedAccount, event, perStorePoints, previousBalance, resolvedStoreNames, now);
    }
  }

  private void recordOrderPaidPointsCredits(
      UserPointsAccount savedAccount,
      OrderPaidKafkaEvent event,
      java.util.List<StoreEarnedPoints> perStorePoints,
      BigDecimal startingBalance,
      java.util.Map<UUID, String> resolvedStoreNames,
      Instant now) {
    String orderRef = event.orderReference().trim();
    boolean multiStore = perStorePoints.size() >= MIN_BATCH_RATE_QUERY_SIZE;
    BigDecimal runningBalance = startingBalance;

    for (StoreEarnedPoints entry : perStorePoints) {
      runningBalance = runningBalance.add(entry.points()).setScale(1, RoundingMode.HALF_UP);
      saveSingleOrderStoreCredit(
          savedAccount, orderRef, entry, multiStore, runningBalance, resolvedStoreNames, now);
    }
  }

  private void saveSingleOrderStoreCredit(
      UserPointsAccount savedAccount,
      String orderRef,
      StoreEarnedPoints entry,
      boolean multiStore,
      BigDecimal runningBalance,
      java.util.Map<UUID, String> resolvedStoreNames,
      Instant now) {
    UUID storeUid = entry.storeUid();
    String storeName =
        storeUid != null
            ? resolvedStoreNames.getOrDefault(
                storeUid, hasText(entry.storeName()) ? entry.storeName() : "Magasin #" + storeUid)
            : "Commande Click & Collect";
    String txRef =
        multiStore && storeUid != null
            ? buildSplitTransactionReference(orderRef, storeUid)
            : orderRef;

    PointsTransaction transaction =
        new PointsTransaction(
            null,
            null,
            txRef,
            savedAccount.userId(),
            storeUid,
            storeName,
            PointsTransactionType.EARN,
            entry.points(),
            runningBalance,
            "ORDER_CLICK_AND_COLLECT",
            "Gain de points commande Click & Collect " + orderRef + " - " + storeName,
            now);

    userPointsPersistencePort.saveTransaction(savedAccount.id(), transaction);

    if (log.isInfoEnabled()) {
      log.info(
          "Points credited for click and collect order: orderRef={}, txRef={}, storeUid={}, userId={}, pointsEarned={}, newBalance={}",
          orderRef,
          txRef,
          storeUid,
          savedAccount.userId(),
          entry.points(),
          runningBalance);
    }
  }

  static String buildSplitTransactionReference(String baseRef, UUID storeUid) {
    String suffix = "#" + storeUid.toString().substring(0, SHORT_UUID_PREFIX_LENGTH);
    int maxBase = MAX_TX_REF_LENGTH - suffix.length();
    String prefix = baseRef.length() > maxBase ? baseRef.substring(0, maxBase) : baseRef;
    return prefix + suffix;
  }

  private record StoreEarnedPoints(UUID storeUid, String storeName, BigDecimal points) {}

  private boolean isTransactionAlreadyProcessed(String txRef) {
    if (userPointsPersistencePort != null
        && userPointsPersistencePort.existsTransactionByReference(txRef)) {
      if (log.isInfoEnabled()) {
        log.info(
            "Physical payment transaction reference {} already processed, skipping (idempotence)",
            txRef);
      }
      return true;
    }
    return false;
  }

  private MerchantLoyaltyRate resolveStoreRate(UUID storeUid) {
    return persistencePort
        .findByStoreUid(storeUid)
        .orElseGet(
            () -> new MerchantLoyaltyRate(storeUid, DEFAULT_EURO_AMOUNT, DEFAULT_POINTS_REWARD));
  }

  private Optional<UserPointsAccount> findExistingAccount(String customerId, String clientCode) {
    if (userPointsPersistencePort == null) {
      return Optional.empty();
    }
    if (customerId != null) {
      Optional<UserPointsAccount> byUserId =
          userPointsPersistencePort.findAccountByUserIdForUpdate(customerId);
      if (byUserId.isPresent()) {
        return byUserId;
      }
    }
    if (clientCode != null) {
      return userPointsPersistencePort.findAccountByClientCodeForUpdate(clientCode);
    }
    return Optional.empty();
  }

  private UserPointsAccount buildAccountToSave(
      Optional<UserPointsAccount> existingAccountOpt,
      String customerId,
      String clientCode,
      BigDecimal pointsEarned,
      Instant now) {
    if (existingAccountOpt.isPresent()) {
      UserPointsAccount existing = existingAccountOpt.get();
      BigDecimal newBalance =
          existing.balance().add(pointsEarned).setScale(1, RoundingMode.HALF_UP);
      return new UserPointsAccount(
          existing.id(),
          existing.userId(),
          clientCode != null ? clientCode : existing.clientCode(),
          newBalance,
          existing.createdAt(),
          now);
    }
    String effectiveUserId = customerId != null ? customerId : clientCode;
    BigDecimal newBalance = pointsEarned.setScale(1, RoundingMode.HALF_UP);
    return new UserPointsAccount(null, effectiveUserId, clientCode, newBalance, now, now);
  }

  private void recordPointsCredit(
      UserPointsAccount savedAccount,
      PhysicalPaymentCompletedEvent event,
      MerchantLoyaltyRate rate,
      BigDecimal pointsEarned,
      BigDecimal newBalance,
      String storeName,
      Instant now) {
    String txRef = event.transactionReference().trim();
    String rateApplied =
        String.format(
            Locale.ROOT, "%.2f EUR = %.1f PTS", rate.getEuroAmount(), rate.getPointsReward());

    PointsTransaction transaction =
        new PointsTransaction(
            null,
            null,
            txRef,
            savedAccount.userId(),
            event.storeUid(),
            storeName,
            PointsTransactionType.EARN,
            pointsEarned,
            newBalance,
            "PHYSICAL_PAYMENT",
            "Gain de points en caisse physique - " + storeName + " (" + rateApplied + ")",
            now);

    userPointsPersistencePort.saveTransaction(savedAccount.id(), transaction);

    if (log.isInfoEnabled()) {
      log.info(
          "Points credited for physical payment: txRef={}, userId={}, storeUid={}, pointsEarned={}, newBalance={}",
          txRef,
          savedAccount.userId(),
          event.storeUid(),
          pointsEarned,
          newBalance);
    }
  }

  private String resolveStoreName(UUID storeUid) {
    if (storeVerificationPort != null) {
      return storeVerificationPort
          .findStoreName(storeUid)
          .filter(this::hasText)
          .orElse("Magasin #" + storeUid);
    }
    return "Magasin #" + storeUid;
  }

  public BigDecimal calculatePoints(
      BigDecimal amount, BigDecimal euroAmount, BigDecimal pointsReward) {
    if (amount == null
        || amount.compareTo(BigDecimal.ZERO) <= 0
        || euroAmount == null
        || euroAmount.compareTo(BigDecimal.ZERO) <= 0
        || pointsReward == null
        || pointsReward.compareTo(BigDecimal.ZERO) <= 0) {
      return BigDecimal.ZERO.setScale(1, RoundingMode.UNNECESSARY);
    }

    BigDecimal rawPoints =
        amount.multiply(pointsReward).divide(euroAmount, 4, RoundingMode.HALF_UP);
    BigDecimal halfSteps =
        rawPoints.multiply(BigDecimal.valueOf(2)).setScale(0, RoundingMode.FLOOR);
    return halfSteps.divide(BigDecimal.valueOf(2), 1, RoundingMode.UNNECESSARY);
  }

  private boolean hasText(String str) {
    return str != null && !str.isBlank();
  }
}
