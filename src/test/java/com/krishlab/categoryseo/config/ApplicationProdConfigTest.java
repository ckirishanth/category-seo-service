package com.krishlab.categoryseo.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.env.MockEnvironment;

class ApplicationProdConfigTest {

  @Test
  void prodConfigBindsExpectedDefaultsAndFailClosedSettings() throws IOException {
    YamlPropertySourceLoader loader = new YamlPropertySourceLoader();
    List<PropertySource<?>> baseSources =
        loader.load("base", new ClassPathResource("application.yaml"));
    List<PropertySource<?>> prodSources =
        loader.load("prod", new ClassPathResource("application-prod.yaml"));

    MockEnvironment env = new MockEnvironment();
    env.setProperty("DB_URL", "jdbc:postgresql://rds.example:5432/seodb?sslmode=verify-full");
    env.setProperty("DB_USERNAME", "seo_app");
    env.setProperty("DB_PASSWORD", "dummy-pass");
    env.setProperty("KAFKA_BOOTSTRAP_SERVERS", "b-1.msk.example:9098");
    env.setProperty("SITEMAP_S3_BUCKET", "category-seo-sitemaps-prod-123456789012");
    env.setProperty("SEO_S3_ENDPOINT", "");

    // Prod overrides base just like Spring Boot's profile ordering.
    prodSources.forEach(ps -> env.getPropertySources().addLast(ps));
    baseSources.forEach(ps -> env.getPropertySources().addLast(ps));

    assertThat(env.getProperty("management.server.port", Integer.class)).isEqualTo(8081);
    assertThat(env.getProperty("springdoc.api-docs.enabled", Boolean.class)).isFalse();
    assertThat(env.getProperty("springdoc.swagger-ui.enabled", Boolean.class)).isFalse();
    assertThat(env.getProperty("seo.s3.path-style-access", Boolean.class)).isFalse();
    assertThat(env.getProperty("spring.kafka.properties.security.protocol")).isEqualTo("SASL_SSL");
    assertThat(env.getProperty("SEO_S3_ENDPOINT")).isEmpty();
    assertThat(env.getProperty("seo.sitemap.public-base-url")).isEqualTo("https://www.krishlab.de");
    assertThat(env.getProperty("seo.admin.api-key")).isEmpty();
    assertThat(env.getProperty("server.error.include-stacktrace")).isEqualTo("never");
    assertThat(env.getProperty("server.error.include-message")).isEqualTo("never");
  }
}
