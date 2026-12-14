package fr.miage.collectivit.loyaltyservice.infrastructure.adapter.out.persistence.repository;

import java.time.Instant;

/**
 * Lightweight projection row selecting only userId and transaction timestamp for sliding-window VFP
 * campaign segmentation without loading full transaction history.
 */
public record UserTransactionTimestampRow(String userId, Instant createdAt) {}
