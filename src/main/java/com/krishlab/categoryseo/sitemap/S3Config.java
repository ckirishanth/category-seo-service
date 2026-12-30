package com.krishlab.categoryseo.sitemap;

import java.net.URI;
import java.time.Duration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.client.config.ClientOverrideConfiguration;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;

@Configuration
@EnableConfigurationProperties(S3Properties.class)
public class S3Config {

  static final Duration API_CALL_TIMEOUT = Duration.ofSeconds(30);
  static final Duration API_CALL_ATTEMPT_TIMEOUT = Duration.ofSeconds(10);

  @Bean
  public S3Client s3Client(S3Properties s3Properties) {
    var builder =
        S3Client.builder()
            .region(Region.of(s3Properties.region()))
            .overrideConfiguration(
                ClientOverrideConfiguration.builder()
                    .apiCallTimeout(API_CALL_TIMEOUT)
                    .apiCallAttemptTimeout(API_CALL_ATTEMPT_TIMEOUT)
                    .build())
            .serviceConfiguration(
                S3Configuration.builder()
                    .pathStyleAccessEnabled(s3Properties.pathStyleAccess())
                    .build());

    if (StringUtils.hasText(s3Properties.endpoint())) {
      builder
          .endpointOverride(URI.create(s3Properties.endpoint().trim()))
          .credentialsProvider(
              StaticCredentialsProvider.create(AwsBasicCredentials.create("test", "test")));
    } else {
      builder.credentialsProvider(DefaultCredentialsProvider.builder().build());
    }

    return builder.build();
  }
}
