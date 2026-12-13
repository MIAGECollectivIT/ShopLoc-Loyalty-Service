package fr.miage.collectivit.loyaltyservice.infrastructure.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import fr.miage.collectivit.loyaltyservice.application.service.LoyaltySegmentsService;
import java.util.List;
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
}
