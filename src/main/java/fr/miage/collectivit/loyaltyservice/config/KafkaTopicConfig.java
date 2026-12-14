package fr.miage.collectivit.loyaltyservice.config;

import java.util.HashMap;
import java.util.Map;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaAdmin;

@Configuration
@SuppressWarnings("PMD.TooManyMethods")
public class KafkaTopicConfig {

  public static final String PHYSICAL_PAYMENTS_TOPIC = "shoploc.physical-payments";
  public static final String PHYSICAL_PAYMENTS_DLT_TOPIC = "shoploc.physical-payments.DLT";
  public static final String ORDER_PAYMENTS_TOPIC = "shoploc.order-payments";
  public static final String ORDER_PAYMENTS_DLT_TOPIC = "shoploc.order-payments.DLT";
  public static final String TRANSACTION_APPROVED_TOPIC = "shoploc.transactions.approved";
  public static final String TRANSACTION_APPROVED_DLT_TOPIC = "shoploc.transactions.approved.DLT";
  public static final String LOYALTY_POINTS_EVENTS_TOPIC = "shoploc.loyalty.points-events";
  public static final String LOYALTY_GIFT_REDEMPTIONS_TOPIC = "shoploc.loyalty.gift-redemptions";
  public static final int DEFAULT_PARTITIONS = 4;
  public static final short DEFAULT_REPLICATION_FACTOR = 1;

  @Value("${spring.kafka.bootstrap-servers:localhost:9092}")
  private String bootstrapServers;

  @Value("${spring.kafka.admin.auto-create:true}")
  private boolean autoCreate;

  @Bean
  @ConditionalOnMissingBean
  public KafkaAdmin kafkaAdmin() {
    Map<String, Object> configs = new HashMap<>();
    configs.put(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
    KafkaAdmin admin = new KafkaAdmin(configs);
    admin.setFatalIfBrokerNotAvailable(false);
    admin.setAutoCreate(autoCreate);
    return admin;
  }

  @Bean
  public NewTopic physicalPaymentsTopic() {
    return TopicBuilder.name(PHYSICAL_PAYMENTS_TOPIC)
        .partitions(DEFAULT_PARTITIONS)
        .replicas(DEFAULT_REPLICATION_FACTOR)
        .build();
  }

  @Bean
  public NewTopic physicalPaymentsDltTopic() {
    return TopicBuilder.name(PHYSICAL_PAYMENTS_DLT_TOPIC)
        .partitions(DEFAULT_PARTITIONS)
        .replicas(DEFAULT_REPLICATION_FACTOR)
        .build();
  }

  @Bean
  public NewTopic orderPaymentsTopic() {
    return TopicBuilder.name(ORDER_PAYMENTS_TOPIC)
        .partitions(DEFAULT_PARTITIONS)
        .replicas(DEFAULT_REPLICATION_FACTOR)
        .build();
  }

  @Bean
  public NewTopic orderPaymentsDltTopic() {
    return TopicBuilder.name(ORDER_PAYMENTS_DLT_TOPIC)
        .partitions(DEFAULT_PARTITIONS)
        .replicas(DEFAULT_REPLICATION_FACTOR)
        .build();
  }

  @Bean
  public NewTopic transactionApprovedTopic() {
    return TopicBuilder.name(TRANSACTION_APPROVED_TOPIC)
        .partitions(DEFAULT_PARTITIONS)
        .replicas(DEFAULT_REPLICATION_FACTOR)
        .build();
  }

  @Bean
  public NewTopic transactionApprovedDltTopic() {
    return TopicBuilder.name(TRANSACTION_APPROVED_DLT_TOPIC)
        .partitions(DEFAULT_PARTITIONS)
        .replicas(DEFAULT_REPLICATION_FACTOR)
        .build();
  }

  @Bean
  public NewTopic loyaltyPointsEventsTopic() {
    return TopicBuilder.name(LOYALTY_POINTS_EVENTS_TOPIC)
        .partitions(DEFAULT_PARTITIONS)
        .replicas(DEFAULT_REPLICATION_FACTOR)
        .build();
  }

  @Bean
  public NewTopic loyaltyGiftRedemptionsTopic() {
    return TopicBuilder.name(LOYALTY_GIFT_REDEMPTIONS_TOPIC)
        .partitions(DEFAULT_PARTITIONS)
        .replicas(DEFAULT_REPLICATION_FACTOR)
        .build();
  }
}
