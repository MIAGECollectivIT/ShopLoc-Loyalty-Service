package fr.miage.collectivit.loyaltyservice.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.annotation.PostConstruct;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.time.Duration;
import java.util.Base64;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import javax.crypto.SecretKey;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
@SuppressWarnings({"PMD.LawOfDemeter", "PMD.TooManyMethods", "PMD.GodClass"})
public class JwtKeyProvider {

  private static final Logger log = LoggerFactory.getLogger(JwtKeyProvider.class);
  private static final int MIN_KEY_BYTES = 32;
  private static final int MIN_RSA_KEY_BYTES = 200;
  private static final int HTTP_STATUS_OK = 200;
  private static final int HTTP_TIMEOUT_SECONDS = 2;
  private static final String PROPERTY_PUBLIC_KEY = "publicKey";
  private static final String RSA_ALGORITHM = "RSA";
  private static final String PUBLIC_KEY_ENDPOINT = "/v1/auth/public-key";

  private final ObjectMapper objectMapper = new ObjectMapper();

  @Value("${application.security.jwt.public-key:}")
  private String publicKeyString;

  @Value("${application.security.jwt.secret-key:}")
  private String secretKeyString;

  @Value("${services.users.url:http://users-service:8080}")
  private String usersServiceUrl;

  @Value("${application.security.jwt.issuer:}")
  private String expectedIssuer;

  @Value("${application.security.jwt.allowed-issuers:}")
  private String allowedIssuersRaw;

  private volatile JwtParser rsaParser;
  private volatile JwtParser hmacParser;

  @PostConstruct
  public void init() {
    if (publicKeyString != null && !publicKeyString.isBlank()) {
      parseRsaPublicKey(publicKeyString);
    }

    if (secretKeyString != null && !secretKeyString.isBlank()) {
      parseHmacSecretKey(secretKeyString);
    }

    if (this.rsaParser == null && this.hmacParser == null) {
      fetchPublicKeyFromUsersService();
    }
  }

  private void parseRsaPublicKey(String rawKey) {
    try {
      String clean =
          rawKey
              .replace("-----BEGIN PUBLIC KEY-----", "")
              .replace("-----END PUBLIC KEY-----", "")
              .replaceAll("\\s+", "");
      byte[] decoded = Base64.getDecoder().decode(clean);
      if (decoded.length > MIN_RSA_KEY_BYTES) {
        KeyFactory keyFactory = KeyFactory.getInstance(RSA_ALGORITHM);
        PublicKey publicKey = keyFactory.generatePublic(new X509EncodedKeySpec(decoded));
        this.rsaParser = Jwts.parser().verifyWith(publicKey).build();
        if (log.isInfoEnabled()) {
          log.info("JWT Validator initialized with asymmetric RSA public key (RS256).");
        }
      }
    } catch (IllegalArgumentException | GeneralSecurityException ex) {
      if (log.isWarnEnabled()) {
        log.warn("Unable to initialize RSA public key: {}", ex.getMessage());
      }
    }
  }

  private void parseHmacSecretKey(String rawKey) {
    try {
      String trimmed = rawKey.trim();
      byte[] keyBytes;
      try {
        keyBytes = Base64.getDecoder().decode(trimmed);
        if (keyBytes.length < MIN_KEY_BYTES) {
          keyBytes = trimmed.getBytes(StandardCharsets.UTF_8);
        }
      } catch (IllegalArgumentException notBase64) {
        keyBytes = trimmed.getBytes(StandardCharsets.UTF_8);
      }
      SecretKey secretKey = Keys.hmacShaKeyFor(keyBytes);
      this.hmacParser = Jwts.parser().verifyWith(secretKey).build();
      if (log.isInfoEnabled()) {
        log.info("JWT Validator initialized with HMAC symmetric key support.");
      }
    } catch (IllegalArgumentException ex) {
      if (log.isWarnEnabled()) {
        log.warn("Unable to initialize HMAC key: {}", ex.getMessage());
      }
    }
  }

  private void validateIssuer(Claims claims) {
    Set<String> allowedIssuers = resolveAllowedIssuers();
    if (allowedIssuers.isEmpty()) {
      return;
    }
    String tokenIssuer = claims.getIssuer();
    if (tokenIssuer == null || !allowedIssuers.contains(tokenIssuer.trim())) {
      throw new SecurityException("Invalid or expired JWT token: unauthorized issuer.");
    }
    verifyInternalServiceRole(claims, tokenIssuer.trim());
  }

  private void verifyInternalServiceRole(Claims claims, String tokenIssuer) {
    String primaryIssuer =
        (expectedIssuer != null && !expectedIssuer.isBlank())
            ? expectedIssuer.trim()
            : "shoploc-auth-service";
    if (primaryIssuer.equals(tokenIssuer)) {
      return;
    }
    String role = extractRole(claims);
    if (!"SERVICE".equalsIgnoreCase(role)) {
      throw new SecurityException(
          "Invalid or expired JWT token: internal service issuer restricted to SERVICE role.");
    }
  }

  private String extractRole(Claims claims) {
    String role = claims.get("role", String.class);
    if (role == null) {
      role = claims.get("userRole", String.class);
    }
    return role != null ? role.trim() : "";
  }

  private Set<String> resolveAllowedIssuers() {
    Set<String> issuers = new HashSet<>();
    if (expectedIssuer != null && !expectedIssuer.isBlank()) {
      issuers.add(expectedIssuer.trim());
    }
    if (allowedIssuersRaw != null && !allowedIssuersRaw.isBlank()) {
      for (String raw : allowedIssuersRaw.split(",")) {
        String trimmed = raw.trim();
        if (!trimmed.isEmpty()) {
          issuers.add(trimmed);
        }
      }
    }
    return issuers;
  }

  public synchronized void fetchPublicKeyFromUsersService() {
    if (usersServiceUrl == null || usersServiceUrl.isBlank()) {
      return;
    }
    String endpoint = usersServiceUrl.replaceAll("/+$", "") + PUBLIC_KEY_ENDPOINT;
    fetchPublicKeyBody(endpoint).ifPresent(body -> applyPublicKeyJson(body, endpoint));
  }

  private void applyPublicKeyJson(String body, String endpoint) {
    try {
      JsonNode root = objectMapper.readTree(body);
      JsonNode keyNode = root.get(PROPERTY_PUBLIC_KEY);
      if (keyNode != null && keyNode.isTextual() && !keyNode.asText().isBlank()) {
        parseRsaPublicKey(keyNode.asText());
        if (log.isInfoEnabled()) {
          log.info("RSA public key dynamically fetched from {}", endpoint);
        }
      }
    } catch (IOException ex) {
      if (log.isDebugEnabled()) {
        log.debug("Unable to parse public key JSON body: {}", ex.getMessage());
      }
    }
  }

  private Optional<String> fetchPublicKeyBody(String endpoint) {
    try (HttpClient client =
        HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(HTTP_TIMEOUT_SECONDS))
            .build()) {
      HttpRequest request =
          HttpRequest.newBuilder()
              .uri(URI.create(endpoint))
              .timeout(Duration.ofSeconds(HTTP_TIMEOUT_SECONDS))
              .GET()
              .build();
      HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
      if (response.statusCode() == HTTP_STATUS_OK) {
        return Optional.of(response.body());
      }
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      if (log.isDebugEnabled()) {
        log.debug("Interrupted while fetching public key: {}", ex.getMessage());
      }
    } catch (IOException | IllegalArgumentException ex) {
      if (log.isDebugEnabled()) {
        log.debug("Unable to fetch public key from users-service at startup: {}", ex.getMessage());
      }
    }
    return Optional.empty();
  }

  public Claims parseSignedClaims(String token) {
    if (rsaParser == null && hmacParser == null) {
      fetchPublicKeyFromUsersService();
    }

    Optional<Claims> claimsOpt = tryParseWithRsa(token);
    if (claimsOpt.isPresent()) {
      Claims claims = claimsOpt.get();
      validateIssuer(claims);
      return claims;
    }

    claimsOpt = tryParseWithHmac(token);
    if (claimsOpt.isPresent()) {
      Claims claims = claimsOpt.get();
      validateIssuer(claims);
      return claims;
    }

    throw new SecurityException("No valid key available to verify JWT token.");
  }

  private Optional<Claims> tryParseWithRsa(String token) {
    if (rsaParser == null) {
      return Optional.empty();
    }
    try {
      return Optional.of(rsaParser.parseSignedClaims(token).getPayload());
    } catch (JwtException | IllegalArgumentException ex) {
      if (hmacParser == null) {
        throw new SecurityException("Invalid or expired JWT token: " + ex.getMessage(), ex);
      }
      return Optional.empty();
    }
  }

  private Optional<Claims> tryParseWithHmac(String token) {
    if (hmacParser == null) {
      return Optional.empty();
    }
    try {
      return Optional.of(hmacParser.parseSignedClaims(token).getPayload());
    } catch (JwtException | IllegalArgumentException ex) {
      throw new SecurityException("Invalid or expired JWT token: " + ex.getMessage(), ex);
    }
  }
}
