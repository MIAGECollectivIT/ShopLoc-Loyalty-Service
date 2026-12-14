package fr.miage.collectivit.loyaltyservice.infrastructure.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import fr.miage.collectivit.loyaltyservice.application.service.LoyaltySegmentsService;
import fr.miage.collectivit.loyaltyservice.infrastructure.adapter.in.web.dto.UserCampaignContextDto;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

@ExtendWith(MockitoExtension.class)
class InternalLoyaltySegmentsControllerTest {

  @Mock private LoyaltySegmentsService loyaltySegmentsService;

  @InjectMocks private InternalLoyaltySegmentsController controller;

  @Test
  void shouldReturnVfpMembers() {
    when(loyaltySegmentsService.getActiveVfpUserIds()).thenReturn(List.of("u-1", "u-2"));

    ResponseEntity<List<String>> response = controller.getVfpMembers();

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(response.getBody()).containsExactly("u-1", "u-2");
  }

  @Test
  void shouldReturnNearVfpMembers() {
    when(loyaltySegmentsService.getNearVfpUserIds(3)).thenReturn(List.of("u-near"));

    ResponseEntity<List<String>> response = controller.getNearVfpMembers(3);

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(response.getBody()).containsExactly("u-near");
  }

  @Test
  void shouldReturnSingleUserContext() {
    UserCampaignContextDto dto = new UserCampaignContextDto(120, true, 5L, 0, 2);
    when(loyaltySegmentsService.getUserCampaignContext("u-1")).thenReturn(dto);

    ResponseEntity<UserCampaignContextDto> response = controller.getUserContext("u-1");

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(response.getBody()).isEqualTo(dto);
  }

  @Test
  void shouldReturnBatchUsersContext() {
    UserCampaignContextDto dto = new UserCampaignContextDto(80, false, 0L, 4, 0);
    when(loyaltySegmentsService.getUsersCampaignContext(List.of("u-1")))
        .thenReturn(Map.of("u-1", dto));

    ResponseEntity<Map<String, UserCampaignContextDto>> response =
        controller.getUsersContext(List.of("u-1"));

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(response.getBody()).containsEntry("u-1", dto);
  }
}
