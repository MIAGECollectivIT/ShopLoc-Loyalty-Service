package fr.miage.collectivit.loyaltyservice.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import fr.miage.collectivit.loyaltyservice.infrastructure.adapter.out.persistence.repository.SpringDataUserVfpStatusRepository;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class LoyaltySegmentsServiceTest {

  @Mock private SpringDataUserVfpStatusRepository vfpStatusRepository;
  @Mock private SalesSegmentsGateway salesSegmentsGateway;

  @InjectMocks private LoyaltySegmentsService loyaltySegmentsService;

  @Test
  void shouldReturnActiveVfpUserIds() {
    when(vfpStatusRepository.findActiveVfpUserIds()).thenReturn(List.of("vfp-1", "vfp-2"));

    List<String> result = loyaltySegmentsService.getActiveVfpUserIds();

    assertThat(result).containsExactly("vfp-1", "vfp-2");
  }

  @Test
  void shouldReturnNearVfpUserIdsExcludingActiveVfpMembers() {
    when(vfpStatusRepository.findActiveVfpUserIds()).thenReturn(List.of("vfp-1"));
    when(salesSegmentsGateway.getUserIdsWithPurchaseCountBetween(15, 3, 9))
        .thenReturn(List.of("vfp-1", "near-1", "near-2"));

    List<String> result = loyaltySegmentsService.getNearVfpUserIds(3);

    assertThat(result).containsExactly("near-1", "near-2");
  }
}
