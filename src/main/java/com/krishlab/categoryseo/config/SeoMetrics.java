package com.krishlab.categoryseo.config;

import com.krishlab.categoryseo.seo.ProductEventValidator;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Centralized Micrometer metrics with bounded tag cardinality. */
@Component
@RequiredArgsConstructor
public class SeoMetrics {

  public static final String CATALOG_EVENTS_PUBLISHED = "seo.catalog.events.published";
  public static final String CATALOG_EVENTS_CONSUMED = "seo.catalog.events.consumed";
  public static final String CATALOG_EVENTS_DLT = "seo.catalog.events.dlt";
  public static final String CATALOG_EVENTS_PROCESSING_DURATION =
      "seo.catalog.events.processing.duration";
  public static final String SITEMAP_PUBLISH_DURATION = "seo.sitemap.publish.duration";
  public static final String SITEMAP_PUBLISH_RUNS = "seo.sitemap.publish.runs";
  public static final String SITEMAP_URLS_PUBLISHED = "seo.sitemap.urls.published";
  public static final String SITEMAP_S3_UPLOAD_ERRORS = "seo.sitemap.s3.upload.errors";

  private final MeterRegistry meterRegistry;

  public Timer.Sample startTimer() {
    return Timer.start(meterRegistry);
  }

  public void recordEventPublished(String locale, String outcome) {
    meterRegistry
        .counter(
            CATALOG_EVENTS_PUBLISHED,
            "locale",
            normalizeLocale(locale),
            "outcome",
            normalizeTag(outcome))
        .increment();
  }

  public void recordEventConsumed(String locale, String outcome) {
    meterRegistry
        .counter(
            CATALOG_EVENTS_CONSUMED,
            "locale",
            normalizeLocale(locale),
            "outcome",
            normalizeTag(outcome))
        .increment();
  }

  public void recordEventDlt(String topic, String exceptionType) {
    meterRegistry
        .counter(
            CATALOG_EVENTS_DLT,
            "topic",
            normalizeTag(topic),
            "exception_type",
            simplifyExceptionType(exceptionType))
        .increment();
  }

  public void stopEventProcessingDuration(Timer.Sample sample, String locale) {
    sample.stop(
        meterRegistry.timer(CATALOG_EVENTS_PROCESSING_DURATION, "locale", normalizeLocale(locale)));
  }

  public void stopSitemapPublishDuration(Timer.Sample sample, String locale) {
    sample.stop(meterRegistry.timer(SITEMAP_PUBLISH_DURATION, "locale", normalizeLocale(locale)));
  }

  public void recordSitemapPublishRun(String locale, String outcome) {
    meterRegistry
        .counter(
            SITEMAP_PUBLISH_RUNS,
            "locale",
            normalizeLocale(locale),
            "outcome",
            normalizeTag(outcome))
        .increment();
  }

  public void recordSitemapUrlsPublished(String locale, int urlsPublished) {
    if (urlsPublished > 0) {
      meterRegistry
          .counter(SITEMAP_URLS_PUBLISHED, "locale", normalizeLocale(locale))
          .increment(urlsPublished);
    }
  }

  public void recordS3UploadError(String locale, String objectType) {
    meterRegistry
        .counter(
            SITEMAP_S3_UPLOAD_ERRORS,
            "locale",
            normalizeLocale(locale),
            "object_type",
            normalizeTag(objectType))
        .increment();
  }

  public static String normalizeLocale(String locale) {
    if (locale != null && ProductEventValidator.SUPPORTED_LOCALES.contains(locale)) {
      return locale;
    }
    return "unknown";
  }

  private static String normalizeTag(String value) {
    return value == null || value.isBlank() ? "unknown" : value;
  }

  private static String simplifyExceptionType(String exceptionType) {
    String normalized = normalizeTag(exceptionType);
    int lastDot = normalized.lastIndexOf('.');
    return lastDot >= 0 && lastDot < normalized.length() - 1
        ? normalized.substring(lastDot + 1)
        : normalized;
  }
}
