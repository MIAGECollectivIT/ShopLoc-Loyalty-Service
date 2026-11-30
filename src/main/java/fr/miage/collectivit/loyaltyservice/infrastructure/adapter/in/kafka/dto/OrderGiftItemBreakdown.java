package fr.miage.collectivit.loyaltyservice.infrastructure.adapter.in.kafka.dto;

import java.util.UUID;

public record OrderGiftItemBreakdown(
    UUID storeUid, UUID giftUid, String giftName, int quantity, int pointsCost) {}
