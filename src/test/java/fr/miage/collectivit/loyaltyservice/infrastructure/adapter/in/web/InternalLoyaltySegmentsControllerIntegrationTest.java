package fr.miage.collectivit.loyaltyservice.infrastructure.adapter.in.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import fr.miage.collectivit.loyaltyservice.application.service.LoyaltySegmentsService;
import fr.miage.collectivit.loyaltyservice.infrastructure.adapter.out.persistence.entity.UserPointsAccountJpaEntity;
import fr.miage.collectivit.loyaltyservice.infrastructure.adapter.out.persistence.repository.SpringDataUserPointsAccountRepository;
import fr.miage.collectivit.loyaltyservice.infrastructure.adapter.out.persistence.repository.SpringDataUserVfpStatusRepository;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import javax.crypto.SecretKey;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

@SpringBootTest
@Transactional
class InternalLoyaltySegmentsControllerIntegrationTest {

  private static final String TEST_SECRET =
      "dGhpc2lzYXZlcnlzZWNyZXRqd3R1c2Vyc3NlcnZpY2VrZXkxMjM0NTY=";

  @Autowired private WebApplicationContext webApplicationContext;
  @Autowired private SpringDataUserPointsAccountRepository accountRepository;
  @Autowired private SpringDataUserVfpStatusRepository vfpStatusRepository;

  private final ObjectMapper objectMapper = new ObjectMapper();
  private MockMvc mockMvc;
  private SecretKey signingKey;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).build();
    signingKey = Keys.hmacShaKeyFor(Base64.getDecoder().decode(TEST_SECRET));
  }

  private String generateToken(String issuer, String role) {
    long now = System.currentTimeMillis();
    return Jwts.builder()
        .id(UUID.randomUUID().toString())
        .subject("caller-" + role)
        .issuer(issuer)
        .issuedAt(new Date(now))
        .expiration(new Date(now + 3_600_000L))
        .claim("userId", UUID.randomUUID().toString())
        .claim("email", "caller@shoploc.internal")
        .claim("role", role)
        .signWith(signingKey)
        .compact();
  }

  @Test
  @DisplayName("POST /users-context with SERVICE token resolves contexts without creating VFP rows")
  void shouldResolveBatchContextInReadOnlyModeForServiceCaller() throws Exception {
    String userId = "batch-user-" + UUID.randomUUID();
    accountRepository.save(
        UserPointsAccountJpaEntity.builder()
            .userId(userId)
            .clientCode("CL" + UUID.randomUUID().toString().substring(0, 8))
            .balance(new BigDecimal("150.0"))
            .createdAt(Instant.now())
            .updatedAt(Instant.now())
            .build());

    String serviceToken = generateToken("shoploc-sales-service", "SERVICE");

    mockMvc
        .perform(
            post("/v1/loyalty/internal/segments/users-context")
                .header("Authorization", "Bearer " + serviceToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(List.of(userId))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$['" + userId + "'].pointsBalance").value(150))
        .andExpect(jsonPath("$['" + userId + "'].isVfp").value(false))
        .andExpect(jsonPath("$['" + userId + "'].vfpRemainingPurchases").value(10));

    // Prove read-only batch lookup did NOT persist a synthetic user_vfp_status row
    org.assertj.core.api.Assertions.assertThat(vfpStatusRepository.findById(userId)).isEmpty();
  }

  @Test
  @DisplayName("POST /users-context rejects batches exceeding MAX_BATCH_SIZE with 400 Bad Request")
  void shouldRejectOversizedBatchRequest() throws Exception {
    List<String> oversized =
        IntStream.range(0, LoyaltySegmentsService.MAX_BATCH_SIZE + 1)
            .mapToObj(i -> "u-" + i)
            .toList();
    String serviceToken = generateToken("shoploc-sales-service", "SERVICE");

    mockMvc
        .perform(
            post("/v1/loyalty/internal/segments/users-context")
                .header("Authorization", "Bearer " + serviceToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(oversized)))
        .andExpect(status().isBadRequest());
  }

  @Test
  @DisplayName("POST /users-context denies CLIENT role with 403 Forbidden")
  void shouldDenyClientRoleOnBatchContext() throws Exception {
    String clientToken = generateToken("shoploc-auth-service", "CLIENT");

    mockMvc
        .perform(
            post("/v1/loyalty/internal/segments/users-context")
                .header("Authorization", "Bearer " + clientToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(List.of("u-1"))))
        .andExpect(status().isForbidden());
  }
}
