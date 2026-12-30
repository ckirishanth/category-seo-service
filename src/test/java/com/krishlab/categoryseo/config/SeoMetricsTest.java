package com.krishlab.categoryseo.config;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

class SeoMetricsTest {

  @Test
  void recordsAllMetricsWithBoundedTags() {
    SimpleMeterRegistry registry = new SimpleMeterRegistry();
    SeoMetrics metrics = new SeoMetrics(registry);

    metrics.recordEventPublished("de_DE", "success");
    metrics.recordEventPublished("xx_XX", "failure");
    metrics.recordEventConsumed("at_AT", "upserted");
    metrics.recordEventDlt("catalog.products.updated.dlt", "java.lang.IllegalArgumentException");

    Timer.Sample eventSample = metrics.startTimer();
    metrics.stopEventProcessingDuration(eventSample, "de_DE");

    Timer.Sample sitemapSample = metrics.startTimer();
    metrics.stopSitemapPublishDuration(sitemapSample, "de_DE");

    metrics.recordSitemapPublishRun("de_DE", "published");
    metrics.recordSitemapUrlsPublished("de_DE", 42);
    metrics.recordSitemapUrlsPublished("de_DE", 0);
    metrics.recordS3UploadError("de_DE", "shard");

    assertThat(
            registry
                .counter(
                    SeoMetrics.CATALOG_EVENTS_PUBLISHED, "locale", "de_DE", "outcome", "success")
                .count())
        .isEqualTo(1.0);
    assertThat(
            registry
                .counter(
                    SeoMetrics.CATALOG_EVENTS_PUBLISHED, "locale", "unknown", "outcome", "failure")
                .count())
        .isEqualTo(1.0);
    assertThat(
            registry
                .counter(
                    SeoMetrics.CATALOG_EVENTS_CONSUMED, "locale", "at_AT", "outcome", "upserted")
                .count())
        .isEqualTo(1.0);
    assertThat(
            registry
                .counter(
                    SeoMetrics.CATALOG_EVENTS_DLT,
                    "topic",
                    "catalog.products.updated.dlt",
                    "exception_type",
                    "IllegalArgumentException")
                .count())
        .isEqualTo(1.0);
    assertThat(
            registry
                .timer(SeoMetrics.CATALOG_EVENTS_PROCESSING_DURATION, "locale", "de_DE")
                .count())
        .isEqualTo(1L);
    assertThat(registry.timer(SeoMetrics.SITEMAP_PUBLISH_DURATION, "locale", "de_DE").count())
        .isEqualTo(1L);
    assertThat(
            registry
                .counter(SeoMetrics.SITEMAP_PUBLISH_RUNS, "locale", "de_DE", "outcome", "published")
                .count())
        .isEqualTo(1.0);
    assertThat(registry.counter(SeoMetrics.SITEMAP_URLS_PUBLISHED, "locale", "de_DE").count())
        .isEqualTo(42.0);
    assertThat(
            registry
                .counter(
                    SeoMetrics.SITEMAP_S3_UPLOAD_ERRORS, "locale", "de_DE", "object_type", "shard")
                .count())
        .isEqualTo(1.0);
  }
}
