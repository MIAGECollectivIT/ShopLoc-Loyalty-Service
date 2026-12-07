package fr.miage.collectivit.loyaltyservice.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.jsonwebtoken.Jwts;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.util.Base64;
import java.util.Date;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class JwtKeyProviderIssuerTest {

  private static KeyPair keyPair;
  private static String publicKeyBase64;

  @BeforeAll
  static void initKeys() throws Exception {
    KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
    kpg.initialize(2048);
    keyPair = kpg.generateKeyPair();
    publicKeyBase64 = Base64.getEncoder().encodeToString(keyPair.getPublic().getEncoded());
  }

  private static JwtKeyProvider providerWithAllowedIssuers() {
    JwtKeyProvider provider = new JwtKeyProvider();
    ReflectionTestUtils.setField(provider, "publicKeyString", publicKeyBase64);
    ReflectionTestUtils.setField(provider, "usersServiceUrl", "");
    ReflectionTestUtils.setField(provider, "expectedIssuer", "shoploc-auth-service");
    ReflectionTestUtils.setField(
        provider,
        "allowedIssuersRaw",
        "shoploc-auth-service,shoploc-sales-service,shoploc-loyalty-service");
    provider.init();
    return provider;
  }

  @Test
  void shouldAcceptUserAndInternalServiceIssuers() {
    JwtKeyProvider provider = providerWithAllowedIssuers();

    for (String issuer :
        new String[] {"shoploc-auth-service", "shoploc-sales-service", "shoploc-loyalty-service"}) {
      String role = "shoploc-auth-service".equals(issuer) ? "CLIENT" : "SERVICE";
      String token =
          Jwts.builder()
              .subject("svc")
              .issuer(issuer)
              .claim("role", role)
              .expiration(new Date(System.currentTimeMillis() + 60_000))
              .signWith(keyPair.getPrivate(), Jwts.SIG.RS256)
              .compact();

      assertThat(provider.parseSignedClaims(token).getIssuer()).isEqualTo(issuer);
    }

    String escalatedServiceToken =
        Jwts.builder()
            .subject("svc")
            .issuer("shoploc-sales-service")
            .claim("role", "ADMIN")
            .expiration(new Date(System.currentTimeMillis() + 60_000))
            .signWith(keyPair.getPrivate(), Jwts.SIG.RS256)
            .compact();
    assertThatThrownBy(() -> provider.parseSignedClaims(escalatedServiceToken))
        .isInstanceOf(SecurityException.class)
        .hasMessageContaining("SERVICE role");
  }

  @Test
  void shouldRejectUnknownOrMissingIssuer() {
    JwtKeyProvider provider = providerWithAllowedIssuers();

    String unknownIssuerToken =
        Jwts.builder()
            .subject("attacker")
            .issuer("untrusted-issuer")
            .expiration(new Date(System.currentTimeMillis() + 60_000))
            .signWith(keyPair.getPrivate(), Jwts.SIG.RS256)
            .compact();
    String missingIssuerToken =
        Jwts.builder()
            .subject("attacker")
            .expiration(new Date(System.currentTimeMillis() + 60_000))
            .signWith(keyPair.getPrivate(), Jwts.SIG.RS256)
            .compact();

    assertThatThrownBy(() -> provider.parseSignedClaims(unknownIssuerToken))
        .isInstanceOf(SecurityException.class)
        .hasMessageContaining("unauthorized issuer");
    assertThatThrownBy(() -> provider.parseSignedClaims(missingIssuerToken))
        .isInstanceOf(SecurityException.class)
        .hasMessageContaining("unauthorized issuer");
  }
}
