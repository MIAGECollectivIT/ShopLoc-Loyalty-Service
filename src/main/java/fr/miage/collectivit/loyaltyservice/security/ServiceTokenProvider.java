package fr.miage.collectivit.loyaltyservice.security;

import io.jsonwebtoken.Jwts;
import jakarta.annotation.PostConstruct;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Base64;
import java.util.Date;
import java.util.Locale;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Generates short-lived machine-to-machine (M2M) internal service JWT tokens signed with asymmetric
 * RS256 cryptography. Defaults to the least-privilege {@code SERVICE} role to align with {@link
 * JwtKeyProvider} internal issuer restrictions (C2).
 */
@Slf4j
@Component
public class ServiceTokenProvider {

  public static final String DEFAULT_SERVICE_ROLE = "SERVICE";
  private static final String LEGACY_ADMIN_ROLE = "ADMIN";
  private static final long TOKEN_VALIDITY_MS = 300_000L;
  private static final long TOKEN_REFRESH_MARGIN_MS = 30_000L;

  @Value("${application.security.jwt.private-key:}")
  private String privateKeyString;

  @Value("${application.security.jwt.service-token-role:SERVICE}")
  private String serviceTokenRole;

  private PrivateKey privateKey;
  private volatile String cachedToken;
  private volatile long cachedTokenExpiresAt;

  @PostConstruct
  public void init() {
    if (privateKeyString != null && !privateKeyString.isBlank()) {
      parseRsaPrivateKey(privateKeyString);
    }
  }

  private void parseRsaPrivateKey(String rawKey) {
    try {
      String clean =
          rawKey
              .replace("-----BEGIN PRIVATE KEY-----", "")
              .replace("-----END PRIVATE KEY-----", "")
              .replaceAll("\\s+", "");
      byte[] decoded = Base64.getDecoder().decode(clean);
      KeyFactory keyFactory = KeyFactory.getInstance("RSA");
      this.privateKey = keyFactory.generatePrivate(new PKCS8EncodedKeySpec(decoded));
      if (log.isInfoEnabled()) {
        log.info("ServiceTokenProvider initialized with RSA private key (RS256).");
      }
    } catch (IllegalArgumentException | java.security.GeneralSecurityException ex) {
      if (log.isWarnEnabled()) {
        log.warn(
            "Unable to initialize RSA private key for ServiceTokenProvider: {}", ex.getMessage());
      }
    }
  }

  /**
   * Generates (or returns a cached) short-lived RS256 service JWT with the configured M2M role
   * ({@code SERVICE} by default).
   */
  public synchronized String generateServiceToken() {
    long now = System.currentTimeMillis();
    if (cachedToken != null && now + TOKEN_REFRESH_MARGIN_MS < cachedTokenExpiresAt) {
      return cachedToken;
    }

    String effectiveRole = resolveEffectiveRole();
    long expiresAt = now + TOKEN_VALIDITY_MS;
    var builder =
        Jwts.builder()
            .id(UUID.randomUUID().toString())
            .subject("loyalty-service")
            .issuer("shoploc-loyalty-service")
            .issuedAt(new Date(now))
            .expiration(new Date(expiresAt))
            .claim("userId", "loyalty-service")
            .claim("email", "loyalty-service@shoploc.internal")
            .claim("role", effectiveRole);

    if (privateKey != null) {
      cachedToken = builder.signWith(privateKey, Jwts.SIG.RS256).compact();
      cachedTokenExpiresAt = expiresAt;
      return cachedToken;
    }
    if (log.isWarnEnabled()) {
      log.warn("No RSA private key configured in ServiceTokenProvider; returning empty token");
    }
    return "";
  }

  /**
   * @deprecated Use {@link #generateServiceToken()} instead (least-privilege {@code SERVICE} role).
   */
  @Deprecated
  public String generateAdminServiceToken() {
    return generateServiceToken();
  }

  private String resolveEffectiveRole() {
    if (serviceTokenRole == null || serviceTokenRole.isBlank()) {
      return DEFAULT_SERVICE_ROLE;
    }
    String normalized = serviceTokenRole.trim().toUpperCase(Locale.ROOT);
    if (DEFAULT_SERVICE_ROLE.equals(normalized) || LEGACY_ADMIN_ROLE.equals(normalized)) {
      return normalized;
    }
    if (log.isWarnEnabled()) {
      log.warn(
          "Unsupported service-token-role '{}'; falling back to '{}'",
          serviceTokenRole,
          DEFAULT_SERVICE_ROLE);
    }
    return DEFAULT_SERVICE_ROLE;
  }
}
