package fr.miage.collectivit.loyaltyservice.security;

import static org.assertj.core.api.Assertions.assertThat;

import io.jsonwebtoken.Claims;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.util.Base64;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class ServiceTokenProviderTest {

  private static String privateKeyBase64;
  private static String publicKeyBase64;

  @BeforeAll
  static void initKeys() throws Exception {
    KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
    kpg.initialize(2048);
    KeyPair keyPair = kpg.generateKeyPair();
    privateKeyBase64 = Base64.getEncoder().encodeToString(keyPair.getPrivate().getEncoded());
    publicKeyBase64 = Base64.getEncoder().encodeToString(keyPair.getPublic().getEncoded());
  }

  private static ServiceTokenProvider createProvider(String configuredRole) {
    ServiceTokenProvider provider = new ServiceTokenProvider();
    ReflectionTestUtils.setField(provider, "privateKeyString", privateKeyBase64);
    if (configuredRole != null) {
      ReflectionTestUtils.setField(provider, "serviceTokenRole", configuredRole);
    }
    provider.init();
    return provider;
  }

  private static JwtKeyProvider createKeyProvider() {
    JwtKeyProvider keyProvider = new JwtKeyProvider();
    ReflectionTestUtils.setField(keyProvider, "publicKeyString", publicKeyBase64);
    ReflectionTestUtils.setField(keyProvider, "usersServiceUrl", "");
    ReflectionTestUtils.setField(keyProvider, "expectedIssuer", "shoploc-auth-service");
    ReflectionTestUtils.setField(
        keyProvider,
        "allowedIssuersRaw",
        "shoploc-auth-service,shoploc-users-service,shoploc-sales-service,shoploc-loyalty-service");
    keyProvider.init();
    return keyProvider;
  }

  @Test
  @DisplayName("Default M2M token uses least-privilege SERVICE role and passes JwtKeyProvider")
  void shouldGenerateServiceRoleTokenAcceptedByJwtKeyProvider() {
    ServiceTokenProvider tokenProvider = createProvider(null);
    JwtKeyProvider keyProvider = createKeyProvider();

    String token = tokenProvider.generateServiceToken();
    assertThat(token).isNotBlank();

    Claims claims = keyProvider.parseSignedClaims(token);
    assertThat(claims.getIssuer()).isEqualTo("shoploc-loyalty-service");
    assertThat(claims.getSubject()).isEqualTo("loyalty-service");
    assertThat(claims.get("role", String.class)).isEqualTo("SERVICE");
    assertThat(tokenProvider.generateServiceToken()).isEqualTo(token);
  }

  @Test
  @DisplayName("Unsupported configured role safely falls back to SERVICE")
  void shouldFallbackToServiceRoleWhenConfiguredRoleIsUnsupported() {
    ServiceTokenProvider tokenProvider = createProvider("SUPERUSER");
    JwtKeyProvider keyProvider = createKeyProvider();

    String token = tokenProvider.generateServiceToken();
    Claims claims = keyProvider.parseSignedClaims(token);

    assertThat(claims.get("role", String.class)).isEqualTo("SERVICE");
  }

  @Test
  @DisplayName("Missing private key returns empty token without throwing")
  void shouldReturnEmptyTokenWhenPrivateKeyNotConfigured() {
    ServiceTokenProvider provider = new ServiceTokenProvider();
    provider.init();

    assertThat(provider.generateServiceToken()).isEmpty();
  }
}
