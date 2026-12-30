package com.krishlab.categoryseo;

import com.krishlab.categoryseo.sitemap.S3Properties;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.containers.localstack.LocalStackContainer;
import org.testcontainers.containers.localstack.LocalStackContainer.Service;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.CreateBucketRequest;
import software.amazon.awssdk.services.s3.model.HeadBucketRequest;
import software.amazon.awssdk.services.s3.model.NoSuchBucketException;

@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

  public static final String TEST_SITEMAP_BUCKET = "krishlab-seo-sitemaps-test";

  @Bean
  @ServiceConnection
  PostgreSQLContainer postgresContainer() {
    return new PostgreSQLContainer(DockerImageName.parse("postgres:17-alpine"));
  }

  @Bean
  @ServiceConnection
  KafkaContainer kafkaContainer() {
    return new KafkaContainer(DockerImageName.parse("apache/kafka-native:4.4.0"));
  }

  @Bean
  LocalStackContainer localStackContainer() {
    return new LocalStackContainer(DockerImageName.parse("localstack/localstack:4.0"))
        .withServices(Service.S3);
  }

  @Bean
  DynamicPropertyRegistrar localStackProperties(LocalStackContainer localStackContainer) {
    return registry -> {
      registry.add(
          "seo.s3.endpoint", () -> localStackContainer.getEndpointOverride(Service.S3).toString());
      registry.add("seo.s3.region", localStackContainer::getRegion);
      registry.add("seo.s3.sitemap-bucket", () -> TEST_SITEMAP_BUCKET);
      registry.add("seo.s3.path-style-access", () -> "true");
    };
  }

  @Bean
  SmartInitializingSingleton localStackBucketInitializer(
      ObjectProvider<S3Client> s3ClientProvider,
      ObjectProvider<S3Properties> s3PropertiesProvider) {
    return () -> {
      S3Client s3Client = s3ClientProvider.getIfAvailable();
      S3Properties s3Properties = s3PropertiesProvider.getIfAvailable();
      if (s3Client == null || s3Properties == null) {
        return;
      }
      String bucket = s3Properties.sitemapBucket();
      try {
        s3Client.headBucket(HeadBucketRequest.builder().bucket(bucket).build());
      } catch (NoSuchBucketException ex) {
        s3Client.createBucket(CreateBucketRequest.builder().bucket(bucket).build());
      }
    };
  }
}
