package fr.miage.collectivit.loyaltyservice.infrastructure.adapter.out.rest;

import fr.miage.collectivit.loyaltyservice.application.service.SalesSegmentsGateway;
import fr.miage.collectivit.loyaltyservice.security.ServiceTokenProvider;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Collections;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Slf4j
@Component
public class SalesSegmentsHttpAdapter implements SalesSegmentsGateway {

  private static final String BEARER_PREFIX = "Bearer ";

  private final RestClient restClient;
  private final ServiceTokenProvider serviceTokenProvider;

  @Autowired
  @SuppressWarnings("PMD.CloseResource")
  public SalesSegmentsHttpAdapter(
      @Value("${services.sales-service.url:http://sales-service:8080}") String salesServiceUrl,
      @Autowired(required = false) ServiceTokenProvider serviceTokenProvider) {
    HttpClient httpClient =
        HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(2))
            .build();
    JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
    factory.setReadTimeout(Duration.ofSeconds(3));
    this.restClient = RestClient.builder().baseUrl(salesServiceUrl).requestFactory(factory).build();
    this.serviceTokenProvider = serviceTokenProvider;
  }

  @Override
  public List<String> getUserIdsWithPurchaseCountBetween(int days, int minCount, int maxCount) {
    try {
      String token =
          serviceTokenProvider != null ? serviceTokenProvider.generateAdminServiceToken() : "";
      List<String> userIds =
          restClient
              .get()
              .uri(
                  uriBuilder ->
                      uriBuilder
                          .path("/v1/sales/internal/segments/purchase-counts")
                          .queryParam("days", days)
                          .queryParam("minCount", minCount)
                          .queryParam("maxCount", maxCount)
                          .build())
              .headers(
                  headers -> {
                    if (token != null && !token.isBlank()) {
                      headers.set(HttpHeaders.AUTHORIZATION, BEARER_PREFIX + token);
                    }
                  })
              .retrieve()
              .body(new ParameterizedTypeReference<List<String>>() {});
      return userIds != null ? userIds : Collections.emptyList();
    } catch (RestClientException ex) {
      if (log.isWarnEnabled()) {
        log.warn("Failed to query purchase-counts from Sales Service: {}", ex.getMessage());
      }
      return Collections.emptyList();
    }
  }
}
