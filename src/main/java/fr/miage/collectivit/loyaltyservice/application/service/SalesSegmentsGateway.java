package fr.miage.collectivit.loyaltyservice.application.service;

import java.util.List;

/** Gateway to query recent purchase counts from Sales Service for VFP segmentation (SLE-345). */
public interface SalesSegmentsGateway {

  List<String> getUserIdsWithPurchaseCountBetween(int days, int minCount, int maxCount);
}
