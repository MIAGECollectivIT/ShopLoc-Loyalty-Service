package fr.miage.collectivit.loyaltyservice.application.service;

import fr.miage.collectivit.loyaltyservice.domain.exception.GiftNotFoundException;
import fr.miage.collectivit.loyaltyservice.domain.exception.InsufficientLoyaltyPointsException;
import fr.miage.collectivit.loyaltyservice.domain.exception.InvalidGiftException;
import fr.miage.collectivit.loyaltyservice.domain.exception.PriorPurchaseRequiredException;
import fr.miage.collectivit.loyaltyservice.domain.exception.UserNotVfpException;
import fr.miage.collectivit.loyaltyservice.domain.model.LoyaltyGift;
import fr.miage.collectivit.loyaltyservice.domain.model.PointsTransaction;
import fr.miage.collectivit.loyaltyservice.domain.model.PointsTransactionType;
import fr.miage.collectivit.loyaltyservice.domain.model.UserPointsAccount;
import fr.miage.collectivit.loyaltyservice.domain.model.UserVfpStatus;
import fr.miage.collectivit.loyaltyservice.domain.port.out.GiftRedemptionEventPublisherPort;
import fr.miage.collectivit.loyaltyservice.domain.port.out.GiftRedemptionEventPublisherPort.GiftRedemptionPayload;
import fr.miage.collectivit.loyaltyservice.domain.port.out.LoyaltyGiftPersistencePort;
import fr.miage.collectivit.loyaltyservice.domain.port.out.SalesTransactionPort;
import fr.miage.collectivit.loyaltyservice.domain.port.out.UserPointsPersistencePort;
import fr.miage.collectivit.loyaltyservice.domain.port.out.UserVfpPersistencePort;
import fr.miage.collectivit.loyaltyservice.infrastructure.adapter.in.kafka.dto.OrderPaidKafkaEvent;
import fr.miage.collectivit.loyaltyservice.infrastructure.adapter.in.web.dto.CreateLoyaltyHoldRequest;
import fr.miage.collectivit.loyaltyservice.infrastructure.adapter.in.web.dto.CreateLoyaltyHoldRequest.HoldItemRequest;
import fr.miage.collectivit.loyaltyservice.infrastructure.adapter.in.web.dto.LoyaltyHoldResponse;
import fr.miage.collectivit.loyaltyservice.infrastructure.adapter.in.web.dto.LoyaltyHoldResponse.HoldItemResponse;
import fr.miage.collectivit.loyaltyservice.infrastructure.adapter.out.persistence.entity.LoyaltyPointsHoldItemJpaEntity;
import fr.miage.collectivit.loyaltyservice.infrastructure.adapter.out.persistence.entity.LoyaltyPointsHoldJpaEntity;
import fr.miage.collectivit.loyaltyservice.infrastructure.adapter.out.persistence.entity.LoyaltyPointsHoldJpaEntity.HoldStatus;
import fr.miage.collectivit.loyaltyservice.infrastructure.adapter.out.persistence.repository.SpringDataLoyaltyPointsHoldRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Supplier;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Manages atomic loyalty points holds and gift stock reservation for Click & Collect orders (Story
 * SLE-41 / SLE-292).
 */
@Slf4j
@Service
@SuppressWarnings({
  "PMD.LawOfDemeter",
  "PMD.ExcessiveImports",
  "PMD.CouplingBetweenObjects",
  "PMD.AvoidInstantiatingObjectsInLoops",
  "PMD.GodClass",
  "PMD.TooManyMethods",
  "PMD.CyclomaticComplexity",
  "PMD.NPathComplexity"
})
public class LoyaltyPointsHoldService {

  private static final String SOURCE_TYPE_CLICK_COLLECT_GIFT = "GIFT_REDEEM_CLICK_AND_COLLECT";
  private static final String GIFT_TX_SUFFIX = "-GIFT";

  private final LoyaltyGiftPersistencePort loyaltyGiftPersistencePort;
  private final UserPointsPersistencePort userPointsPersistencePort;
  private final UserVfpPersistencePort userVfpPersistencePort;
  private final SalesTransactionPort salesTransactionPort;
  private final SpringDataLoyaltyPointsHoldRepository holdRepository;
  private final TransactionTemplate transactionTemplate;

  @Autowired(required = false)
  private GiftRedemptionEventPublisherPort giftRedemptionEventPublisherPort;

  @Autowired
  public LoyaltyPointsHoldService(
      LoyaltyGiftPersistencePort loyaltyGiftPersistencePort,
      UserPointsPersistencePort userPointsPersistencePort,
      UserVfpPersistencePort userVfpPersistencePort,
      SalesTransactionPort salesTransactionPort,
      SpringDataLoyaltyPointsHoldRepository holdRepository,
      TransactionTemplate transactionTemplate) {
    this.loyaltyGiftPersistencePort = loyaltyGiftPersistencePort;
    this.userPointsPersistencePort = userPointsPersistencePort;
    this.userVfpPersistencePort = userVfpPersistencePort;
    this.salesTransactionPort = salesTransactionPort;
    this.holdRepository = holdRepository;
    this.transactionTemplate = transactionTemplate;
  }

  public LoyaltyPointsHoldService(
      LoyaltyGiftPersistencePort loyaltyGiftPersistencePort,
      UserPointsPersistencePort userPointsPersistencePort,
      UserVfpPersistencePort userVfpPersistencePort,
      SalesTransactionPort salesTransactionPort,
      SpringDataLoyaltyPointsHoldRepository holdRepository) {
    this(
        loyaltyGiftPersistencePort,
        userPointsPersistencePort,
        userVfpPersistencePort,
        salesTransactionPort,
        holdRepository,
        null);
  }

  public LoyaltyHoldResponse createHold(CreateLoyaltyHoldRequest request) {
    String orderRef = request.orderReference().trim();
    Optional<LoyaltyPointsHoldJpaEntity> existing = holdRepository.findByOrderReference(orderRef);
    if (existing.isPresent()) {
      return toResponse(existing.get());
    }

    String userId = request.userId().trim();
    Map<GiftKey, Integer> aggregated = aggregateItems(request.items());
    // Network I/O (sales-service) is executed outside the DB transaction.
    verifyPriorPurchases(userId, aggregated);

    return executeInTransaction(
        () -> {
          Optional<LoyaltyPointsHoldJpaEntity> existingInTx =
              holdRepository.findByOrderReference(orderRef);
          if (existingInTx.isPresent()) {
            return toResponse(existingInTx.get());
          }

          UserPointsAccount account =
              userPointsPersistencePort
                  .findAccountByUserIdForUpdate(userId)
                  .orElseThrow(
                      () ->
                          new InsufficientLoyaltyPointsException(
                              "Solde de points insuffisant : aucun compte fidélité actif."));

          BigDecimal activeHeld =
              Objects.requireNonNullElse(
                  holdRepository.sumTotalPointsByUserIdAndStatus(userId, HoldStatus.ACTIVE),
                  BigDecimal.ZERO);
          BigDecimal availablePoints = account.balance().subtract(activeHeld).max(BigDecimal.ZERO);
          boolean isVfp =
              userVfpPersistencePort.findByUserId(userId).map(UserVfpStatus::isVfp).orElse(false);

          List<LoyaltyPointsHoldItemJpaEntity> holdItems = new ArrayList<>();
          long totalPointsLong = reserveGifts(aggregated, isVfp, holdItems);

          BigDecimal totalPoints =
              BigDecimal.valueOf(totalPointsLong).setScale(1, RoundingMode.HALF_UP);
          if (availablePoints.compareTo(totalPoints) < 0) {
            throw new InsufficientLoyaltyPointsException(
                String.format(
                    Locale.ROOT,
                    "Solde de points insuffisant : disponible %.1f pts, requis %.1f pts.",
                    availablePoints,
                    totalPoints));
          }

          LoyaltyPointsHoldJpaEntity hold =
              LoyaltyPointsHoldJpaEntity.builder()
                  .uid(UUID.randomUUID())
                  .orderReference(orderRef)
                  .userId(userId)
                  .totalPoints(totalPoints)
                  .status(HoldStatus.ACTIVE)
                  .expiresAt(request.expiresAt())
                  .items(new ArrayList<>())
                  .build();
          holdItems.forEach(hold::addItem);

          LoyaltyPointsHoldJpaEntity saved = holdRepository.save(hold);
          if (log.isInfoEnabled()) {
            log.info(
                "Created loyalty hold for order={}, user={}, totalPoints={}",
                orderRef,
                userId,
                totalPoints);
          }
          return toResponse(saved);
        });
  }

  private <T> T executeInTransaction(Supplier<T> action) {
    if (transactionTemplate != null) {
      return transactionTemplate.execute(status -> action.get());
    }
    return action.get();
  }

  private void verifyPriorPurchases(String userId, Map<GiftKey, Integer> aggregated) {
    Set<UUID> distinctStores =
        aggregated.keySet().stream()
            .map(GiftKey::storeUid)
            .collect(java.util.stream.Collectors.toSet());
    for (UUID storeUid : distinctStores) {
      boolean hasLocalEarn = userPointsPersistencePort.hasPriorPurchaseInStore(userId, storeUid);
      if (!hasLocalEarn && !salesTransactionPort.hasCustomerPurchasedInStore(userId, storeUid)) {
        throw new PriorPurchaseRequiredException(
            "Un achat antérieur chez ce commerçant est requis pour commander un cadeau.");
      }
    }
  }

  private long reserveGifts(
      Map<GiftKey, Integer> aggregated,
      boolean isVfp,
      List<LoyaltyPointsHoldItemJpaEntity> holdItems) {
    long totalPointsLong = 0L;
    for (Map.Entry<GiftKey, Integer> entry : aggregated.entrySet()) {
      UUID storeUid = entry.getKey().storeUid();
      UUID giftUid = entry.getKey().giftUid();
      int qty = entry.getValue();

      LoyaltyGift gift =
          loyaltyGiftPersistencePort
              .findByUidAndStoreUidForUpdate(giftUid, storeUid)
              .orElseThrow(() -> new GiftNotFoundException(storeUid, giftUid));

      if (!gift.isActive()) {
        throw new InvalidGiftException("Le cadeau \"" + gift.getName() + "\" n'est plus actif.");
      }
      if (gift.isVfpExclusive() && !isVfp) {
        throw new UserNotVfpException(
            "Le cadeau \"" + gift.getName() + "\" est réservé aux membres VFP.");
      }

      gift.adjustStock(-qty);
      loyaltyGiftPersistencePort.save(gift);

      long linePoints = Math.multiplyExact((long) gift.getPointsCost(), qty);
      totalPointsLong = Math.addExact(totalPointsLong, linePoints);

      holdItems.add(
          LoyaltyPointsHoldItemJpaEntity.builder()
              .storeUid(storeUid)
              .giftUid(giftUid)
              .giftName(gift.getName())
              .unitPointsCost(gift.getPointsCost())
              .quantity(qty)
              .build());
    }
    return totalPointsLong;
  }

  @Transactional
  public void releaseHold(String orderReference) {
    if (orderReference == null || orderReference.isBlank()) {
      return;
    }
    Optional<LoyaltyPointsHoldJpaEntity> optHold =
        holdRepository.findByOrderReferenceForUpdate(orderReference.trim());
    if (optHold.isEmpty()) {
      return;
    }
    LoyaltyPointsHoldJpaEntity hold = optHold.get();
    if (hold.getStatus() != HoldStatus.ACTIVE) {
      return;
    }
    restoreGiftStocks(hold);
    hold.setStatus(HoldStatus.RELEASED);
    hold.setUpdatedAt(Instant.now());
    holdRepository.save(hold);
    if (log.isInfoEnabled()) {
      log.info("Released loyalty hold for order={}", hold.getOrderReference());
    }
  }

  private static final int MIN_MULTI_STORE_COUNT = 2;
  private static final String GIFT_REDEMPTION_DESC_PREFIX = "Gift redemption Click & Collect ";

  @Transactional
  public void commitHold(OrderPaidKafkaEvent event) {
    if (event == null || event.orderReference() == null || event.orderReference().isBlank()) {
      return;
    }
    String orderRef = event.orderReference().trim();
    String txRef = orderRef + GIFT_TX_SUFFIX;
    if (userPointsPersistencePort.existsTransactionByReference(txRef)) {
      return;
    }

    Optional<LoyaltyPointsHoldJpaEntity> optHold =
        holdRepository.findByOrderReferenceForUpdate(orderRef);
    if (optHold.isPresent()) {
      commitExistingHold(optHold.get(), txRef, orderRef);
      return;
    }

    commitFallbackDebit(event, txRef, orderRef);
  }

  private void commitExistingHold(LoyaltyPointsHoldJpaEntity hold, String txRef, String orderRef) {
    if (hold.getStatus() == HoldStatus.COMMITTED || hold.getStatus() != HoldStatus.ACTIVE) {
      return;
    }
    java.util.Map<UUID, BigDecimal> perStorePoints = groupHoldPointsByStore(hold);
    if (perStorePoints.size() >= MIN_MULTI_STORE_COUNT) {
      debitAndRecordPerStoreTransactions(
          hold.getUserId(),
          hold.getTotalPoints(),
          txRef,
          orderRef,
          perStorePoints,
          buildHoldDescription(orderRef, hold),
          false);
    } else {
      debitAndRecordTransaction(
          hold.getUserId(),
          hold.getTotalPoints(),
          txRef,
          orderRef,
          resolveHoldStoreUid(hold),
          buildHoldDescription(orderRef, hold),
          false);
    }
    hold.setStatus(HoldStatus.COMMITTED);
    hold.setUpdatedAt(Instant.now());
    holdRepository.save(hold);
    publishHoldGiftRedemptions(hold, txRef);
  }

  private void commitFallbackDebit(OrderPaidKafkaEvent event, String txRef, String orderRef) {
    int fallbackPoints = event.totalPointsCost() != null ? event.totalPointsCost() : 0;
    if (fallbackPoints <= 0 || event.customerId() == null || event.customerId().isBlank()) {
      return;
    }
    if (log.isWarnEnabled()) {
      log.warn(
          "No active hold found for paid order={}; applying direct points debit fallback ({} pts)",
          orderRef,
          fallbackPoints);
    }
    BigDecimal pointsToDebit = BigDecimal.valueOf(fallbackPoints).setScale(1, RoundingMode.HALF_UP);
    String desc = GIFT_REDEMPTION_DESC_PREFIX + orderRef;
    java.util.Map<UUID, BigDecimal> fallbackPerStore = groupEventGiftPointsByStore(event);
    if (fallbackPerStore.size() >= MIN_MULTI_STORE_COUNT) {
      debitAndRecordPerStoreTransactions(
          event.customerId().trim(), pointsToDebit, txRef, orderRef, fallbackPerStore, desc, true);
      publishFallbackGiftRedemptions(event, txRef);
      return;
    }
    UUID storeUid =
        event.gifts() != null && !event.gifts().isEmpty() ? event.gifts().get(0).storeUid() : null;
    debitAndRecordTransaction(
        event.customerId().trim(), pointsToDebit, txRef, orderRef, storeUid, desc, true);
    publishFallbackGiftRedemptions(event, txRef);
  }

  private void publishHoldGiftRedemptions(LoyaltyPointsHoldJpaEntity hold, String txRef) {
    if (giftRedemptionEventPublisherPort == null || hold.getItems() == null) {
      return;
    }
    Instant now = Instant.now();
    List<GiftRedemptionPayload> payloads =
        hold.getItems().stream()
            .filter(
                item ->
                    item.getStoreUid() != null
                        && item.getGiftUid() != null
                        && item.getQuantity() != null
                        && item.getQuantity() > 0)
            .map(
                item -> {
                  int unitPts = item.getUnitPointsCost() != null ? item.getUnitPointsCost() : 0;
                  int qty = item.getQuantity();
                  return new GiftRedemptionPayload(
                      txRef + ":" + item.getGiftUid(),
                      item.getStoreUid(),
                      item.getGiftUid(),
                      item.getGiftName(),
                      qty,
                      unitPts,
                      unitPts * qty,
                      SOURCE_TYPE_CLICK_COLLECT_GIFT,
                      now);
                })
            .toList();
    giftRedemptionEventPublisherPort.publishGiftRedemptions(payloads);
  }

  private void publishFallbackGiftRedemptions(OrderPaidKafkaEvent event, String txRef) {
    if (giftRedemptionEventPublisherPort == null || event.gifts() == null) {
      return;
    }
    Instant now = event.timestamp() != null ? event.timestamp() : Instant.now();
    List<GiftRedemptionPayload> payloads =
        event.gifts().stream()
            .filter(
                gift -> gift.storeUid() != null && gift.giftUid() != null && gift.quantity() > 0)
            .map(
                gift -> {
                  int unitPts = gift.pointsCost();
                  int qty = gift.quantity();
                  return new GiftRedemptionPayload(
                      txRef + ":" + gift.giftUid(),
                      gift.storeUid(),
                      gift.giftUid(),
                      gift.giftName(),
                      qty,
                      unitPts,
                      unitPts * qty,
                      SOURCE_TYPE_CLICK_COLLECT_GIFT,
                      now);
                })
            .toList();
    giftRedemptionEventPublisherPort.publishGiftRedemptions(payloads);
  }

  private java.util.Map<UUID, BigDecimal> groupHoldPointsByStore(LoyaltyPointsHoldJpaEntity hold) {
    java.util.Map<UUID, BigDecimal> map = new java.util.LinkedHashMap<>();
    if (hold.getItems() == null) {
      return map;
    }
    for (LoyaltyPointsHoldItemJpaEntity item : hold.getItems()) {
      if (item.getStoreUid() != null
          && item.getUnitPointsCost() != null
          && item.getQuantity() != null) {
        BigDecimal pts =
            BigDecimal.valueOf((long) item.getUnitPointsCost() * item.getQuantity())
                .setScale(1, RoundingMode.HALF_UP);
        if (pts.compareTo(BigDecimal.ZERO) > 0) {
          map.merge(item.getStoreUid(), pts, BigDecimal::add);
        }
      }
    }
    return map;
  }

  private java.util.Map<UUID, BigDecimal> groupEventGiftPointsByStore(OrderPaidKafkaEvent event) {
    java.util.Map<UUID, BigDecimal> map = new java.util.LinkedHashMap<>();
    if (event.gifts() == null) {
      return map;
    }
    for (var gift : event.gifts()) {
      if (gift != null && gift.storeUid() != null && gift.pointsCost() > 0 && gift.quantity() > 0) {
        BigDecimal pts =
            BigDecimal.valueOf((long) gift.pointsCost() * gift.quantity())
                .setScale(1, RoundingMode.HALF_UP);
        map.merge(gift.storeUid(), pts, BigDecimal::add);
      }
    }
    return map;
  }

  private void debitAndRecordPerStoreTransactions(
      String userId,
      BigDecimal totalPointsToDebit,
      String baseTxRef,
      String orderRef,
      java.util.Map<UUID, BigDecimal> perStorePoints,
      String description,
      boolean deductActiveHolds) {
    UserPointsAccount account =
        userPointsPersistencePort
            .findAccountByUserIdForUpdate(userId)
            .orElseThrow(
                () ->
                    new InsufficientLoyaltyPointsException(
                        "Insufficient loyalty points: no active account for user " + userId));

    BigDecimal availableBalance = account.balance();
    if (deductActiveHolds) {
      BigDecimal activeHeld =
          Objects.requireNonNullElse(
              holdRepository.sumTotalPointsByUserIdAndStatus(userId, HoldStatus.ACTIVE),
              BigDecimal.ZERO);
      availableBalance = availableBalance.subtract(activeHeld).max(BigDecimal.ZERO);
    }

    if (availableBalance.compareTo(totalPointsToDebit) < 0) {
      throw new InsufficientLoyaltyPointsException(
          String.format(
              Locale.ROOT,
              "Insufficient loyalty points for order %s: available %.1f pts, required %.1f pts.",
              orderRef,
              availableBalance,
              totalPointsToDebit));
    }

    Instant now = Instant.now();
    BigDecimal finalBalance =
        account.balance().subtract(totalPointsToDebit).setScale(1, RoundingMode.HALF_UP);
    UserPointsAccount updatedAccount =
        new UserPointsAccount(
            account.id(),
            account.userId(),
            account.clientCode(),
            finalBalance,
            account.createdAt(),
            now);
    UserPointsAccount savedAccount = userPointsPersistencePort.saveAccount(updatedAccount);

    BigDecimal runningBalance = account.balance();
    for (java.util.Map.Entry<UUID, BigDecimal> entry : perStorePoints.entrySet()) {
      UUID storeUid = entry.getKey();
      BigDecimal storePts = entry.getValue().setScale(1, RoundingMode.HALF_UP);
      String splitRef = PointsAccountService.buildSplitTransactionReference(baseTxRef, storeUid);
      if (userPointsPersistencePort.existsTransactionByReference(splitRef)) {
        continue;
      }
      runningBalance =
          runningBalance.subtract(storePts).max(BigDecimal.ZERO).setScale(1, RoundingMode.HALF_UP);
      PointsTransaction transaction =
          new PointsTransaction(
              null,
              null,
              splitRef,
              savedAccount.userId(),
              storeUid,
              null,
              PointsTransactionType.REDEEM,
              storePts,
              runningBalance,
              SOURCE_TYPE_CLICK_COLLECT_GIFT,
              description,
              now);
      userPointsPersistencePort.saveTransaction(savedAccount.id(), transaction);
    }
  }

  private void debitAndRecordTransaction(
      String userId,
      BigDecimal pointsToDebit,
      String txRef,
      String orderRef,
      UUID storeUid,
      String description,
      boolean deductActiveHolds) {
    UserPointsAccount account =
        userPointsPersistencePort
            .findAccountByUserIdForUpdate(userId)
            .orElseThrow(
                () ->
                    new InsufficientLoyaltyPointsException(
                        "Insufficient loyalty points: no active account for user " + userId));

    BigDecimal availableBalance = account.balance();
    if (deductActiveHolds) {
      BigDecimal activeHeld =
          Objects.requireNonNullElse(
              holdRepository.sumTotalPointsByUserIdAndStatus(userId, HoldStatus.ACTIVE),
              BigDecimal.ZERO);
      availableBalance = availableBalance.subtract(activeHeld).max(BigDecimal.ZERO);
    }

    if (availableBalance.compareTo(pointsToDebit) < 0) {
      throw new InsufficientLoyaltyPointsException(
          String.format(
              Locale.ROOT,
              "Insufficient loyalty points for order %s: available %.1f pts, required %.1f pts.",
              orderRef,
              availableBalance,
              pointsToDebit));
    }

    Instant now = Instant.now();
    BigDecimal newBalance =
        account.balance().subtract(pointsToDebit).setScale(1, RoundingMode.HALF_UP);
    UserPointsAccount updatedAccount =
        new UserPointsAccount(
            account.id(),
            account.userId(),
            account.clientCode(),
            newBalance,
            account.createdAt(),
            now);
    UserPointsAccount savedAccount = userPointsPersistencePort.saveAccount(updatedAccount);

    PointsTransaction transaction =
        new PointsTransaction(
            null,
            null,
            txRef,
            savedAccount.userId(),
            storeUid,
            null,
            PointsTransactionType.REDEEM,
            pointsToDebit,
            newBalance,
            SOURCE_TYPE_CLICK_COLLECT_GIFT,
            description,
            now);
    userPointsPersistencePort.saveTransaction(savedAccount.id(), transaction);

    if (log.isInfoEnabled()) {
      log.info(
          "Committed loyalty points debit: order={}, txRef={}, pointsDebited={}, newBalance={}",
          orderRef,
          txRef,
          pointsToDebit,
          newBalance);
    }
  }

  private UUID resolveHoldStoreUid(LoyaltyPointsHoldJpaEntity hold) {
    if (hold.getItems() == null || hold.getItems().isEmpty()) {
      return null;
    }
    return hold.getItems().get(0).getStoreUid();
  }

  private String buildHoldDescription(String orderRef, LoyaltyPointsHoldJpaEntity hold) {
    if (hold.getItems() == null || hold.getItems().isEmpty()) {
      return GIFT_REDEMPTION_DESC_PREFIX + orderRef;
    }
    String names =
        hold.getItems().stream()
            .map(i -> i.getQuantity() + "x " + i.getGiftName())
            .collect(java.util.stream.Collectors.joining(", "));
    String full = "Gift redemption Click & Collect " + orderRef + " (" + names + ")";
    return full.length() > 255 ? full.substring(0, 252) + "..." : full;
  }

  @Scheduled(fixedDelay = 60_000L)
  @Transactional
  public void expireStaleHolds() {
    Instant now = Instant.now();
    List<LoyaltyPointsHoldJpaEntity> expired =
        holdRepository.findByStatusAndExpiresAtBefore(HoldStatus.ACTIVE, now);
    List<LoyaltyPointsHoldJpaEntity> released = new ArrayList<>();
    for (LoyaltyPointsHoldJpaEntity hold : expired) {
      if (hold.getStatus() != HoldStatus.ACTIVE) {
        continue;
      }
      restoreGiftStocks(hold);
      hold.setStatus(HoldStatus.RELEASED);
      hold.setUpdatedAt(now);
      released.add(hold);
    }
    if (!released.isEmpty()) {
      holdRepository.saveAll(released);
    }
  }

  private void restoreGiftStocks(LoyaltyPointsHoldJpaEntity hold) {
    List<LoyaltyPointsHoldItemJpaEntity> sortedItems = new ArrayList<>(hold.getItems());
    sortedItems.sort(
        Comparator.comparing(LoyaltyPointsHoldItemJpaEntity::getStoreUid)
            .thenComparing(LoyaltyPointsHoldItemJpaEntity::getGiftUid));
    for (LoyaltyPointsHoldItemJpaEntity item : sortedItems) {
      loyaltyGiftPersistencePort
          .findByUidAndStoreUidForUpdate(item.getGiftUid(), item.getStoreUid())
          .ifPresent(
              gift -> {
                gift.adjustStock(item.getQuantity());
                loyaltyGiftPersistencePort.save(gift);
              });
    }
  }

  private Map<GiftKey, Integer> aggregateItems(List<HoldItemRequest> items) {
    Map<GiftKey, Integer> map = new TreeMap<>();
    for (HoldItemRequest item : items) {
      map.merge(new GiftKey(item.storeUid(), item.giftUid()), item.quantity(), Math::addExact);
    }
    return map;
  }

  private LoyaltyHoldResponse toResponse(LoyaltyPointsHoldJpaEntity hold) {
    List<HoldItemResponse> itemResponses =
        hold.getItems().stream()
            .map(
                i ->
                    new HoldItemResponse(
                        i.getStoreUid(),
                        i.getGiftUid(),
                        i.getGiftName(),
                        i.getUnitPointsCost(),
                        i.getQuantity()))
            .toList();
    return new LoyaltyHoldResponse(
        hold.getUid(),
        hold.getOrderReference(),
        hold.getUserId(),
        hold.getTotalPoints(),
        hold.getStatus().name(),
        hold.getExpiresAt(),
        itemResponses);
  }

  private record GiftKey(UUID storeUid, UUID giftUid) implements Comparable<GiftKey> {
    private static final Comparator<GiftKey> COMPARATOR =
        Comparator.comparing(GiftKey::storeUid).thenComparing(GiftKey::giftUid);

    @Override
    public int compareTo(GiftKey other) {
      return COMPARATOR.compare(this, other);
    }
  }
}
