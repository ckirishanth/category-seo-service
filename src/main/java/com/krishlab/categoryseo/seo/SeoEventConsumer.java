package com.krishlab.categoryseo.seo;

import com.krishlab.categoryseo.catalog.ProductUpdatedEvent;
import com.krishlab.categoryseo.config.CorrelationIdFilter;
import com.krishlab.categoryseo.config.SeoMetrics;
import io.micrometer.core.instrument.Timer;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.MDC;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.kafka.annotation.BackOff;
import org.springframework.kafka.annotation.DltHandler;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.annotation.RetryableTopic;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

@Slf4j
@Component
@RequiredArgsConstructor
public class SeoEventConsumer {

  private static final String MDC_EVENT_ID = "eventId";
  private static final String MDC_PRODUCT_ID = "productId";
  private static final String MDC_LOCALE = "locale";

  private final ProductEventValidator validator;
  private final SeoGeneratorService seoGenerator;
  private final SeoPageRepository repository;
  private final SeoRedirectRepository redirectRepository;
  private final SeoMetrics seoMetrics;

  @RetryableTopic(
      backOff = @BackOff(delay = 1000, multiplier = 2.0),
      dltTopicSuffix = ".dlt",
      kafkaTemplate = "kafkaTemplate",
      exclude = {IllegalArgumentException.class, DataIntegrityViolationException.class})
  @KafkaListener(
      topics = "${seo.kafka.catalog-topic}",
      groupId = "${spring.kafka.consumer.group-id}")
  @Transactional
  public void onProductUpdated(ConsumerRecord<String, ProductUpdatedEvent> record) {
    ProductUpdatedEvent event = record != null ? record.value() : null;
    String locale = event != null ? event.locale() : null;
    String correlationId = extractCorrelationId(record, event);
    Timer.Sample sample = seoMetrics.startTimer();

    MDC.put(CorrelationIdFilter.MDC_KEY, correlationId);
    if (event != null) {
      if (event.eventId() != null) {
        MDC.put(MDC_EVENT_ID, event.eventId().toString());
      }
      if (event.productId() != null) {
        MDC.put(MDC_PRODUCT_ID, event.productId());
      }
      if (event.locale() != null) {
        MDC.put(MDC_LOCALE, event.locale());
      }
    }

    String outcome = "failed";
    try {
      validator.validate(event);

      Instant processedAt = Instant.now();
      ProductLifecycleStatus lifecycleStatus =
          Objects.requireNonNull(event).effectiveLifecycleStatus();
      boolean inStock = lifecycleStatus.isInStock();
      String currency = event.effectiveCurrency();
      String slug = seoGenerator.buildCanonicalSlug(event);
      String canonicalUrl = seoGenerator.buildCanonicalUrl(event.locale(), slug);
      String metaDescription = seoGenerator.buildMetaDescription(event);
      JsonNode jsonLd = seoGenerator.buildJsonLd(event, canonicalUrl);

      Optional<String> previousSlug =
          repository
              .findByIdForUpdate(new SeoPageId(event.locale(), event.productId()))
              .map(SeoPage::getCanonicalSlug);

      int affectedRows =
          repository.upsertIfNewer(
              event.locale(),
              event.productId(),
              event.categoryId(),
              slug,
              canonicalUrl,
              metaDescription,
              jsonLd.toString(),
              inStock,
              lifecycleStatus.name(),
              blankToNull(event.brand()),
              blankToNull(event.gtin()),
              blankToNull(event.mpn()),
              currency,
              event.eventVersion(),
              event.eventId(),
              processedAt);

      if (affectedRows == 0) {
        outcome = "stale_ignored";
        log.info(
            "Skipped duplicate or stale event locale={} productId={} incomingVersion={}",
            event.locale(),
            event.productId(),
            event.eventVersion());
        return;
      }

      if (previousSlug.isPresent() && !previousSlug.get().equals(slug)) {
        recordSlugRedirect(
            event.locale(), event.productId(), previousSlug.get(), slug, canonicalUrl, processedAt);
      }

      outcome = "upserted";
      log.info(
          "Upserted SEO metadata locale={} productId={} version={} status={} canonicalUrl={}",
          event.locale(),
          event.productId(),
          event.eventVersion(),
          lifecycleStatus,
          canonicalUrl);
    } catch (IllegalArgumentException ex) {
      outcome = "validation_failed";
      throw ex;
    } finally {
      seoMetrics.recordEventConsumed(locale, outcome);
      seoMetrics.stopEventProcessingDuration(sample, locale);
      clearMdc();
    }
  }

  private void recordSlugRedirect(
      String locale,
      String productId,
      String oldSlug,
      String newSlug,
      String canonicalUrl,
      Instant updatedAt) {
    // Remove any prior redirect whose old_slug matches the new canonical slug (title reverted)
    redirectRepository.deleteSelfRedirect(locale, productId, newSlug);
    redirectRepository.upsertRedirect(locale, oldSlug, newSlug, productId, canonicalUrl, updatedAt);
    // Flatten any existing chains for this product so all old slugs jump directly to newSlug
    int flattened =
        redirectRepository.flattenRedirectsForProduct(
            locale, productId, newSlug, canonicalUrl, updatedAt);
    log.info(
        "Recorded slug redirect locale={} productId={} {} -> {} (flattened={})",
        locale,
        productId,
        oldSlug,
        newSlug,
        flattened);
  }

  @DltHandler
  public void handleDeadLetter(
      ConsumerRecord<String, Object> record,
      @Header(name = KafkaHeaders.RECEIVED_TOPIC, required = false) String topic,
      @Header(name = KafkaHeaders.RECEIVED_KEY, required = false) String key,
      @Header(name = KafkaHeaders.OFFSET, required = false) Long offset,
      @Header(name = KafkaHeaders.DLT_EXCEPTION_MESSAGE, required = false)
          String dltExceptionMessage,
      @Header(name = KafkaHeaders.DLT_EXCEPTION_FQCN, required = false) String dltExceptionFqcn) {
    Object value = record != null ? record.value() : null;
    ProductUpdatedEvent failedEvent = value instanceof ProductUpdatedEvent evt ? evt : null;
    String correlationId = extractCorrelationId(record, failedEvent);

    MDC.put(CorrelationIdFilter.MDC_KEY, correlationId);
    if (failedEvent != null) {
      if (failedEvent.eventId() != null) {
        MDC.put(MDC_EVENT_ID, failedEvent.eventId().toString());
      }
      if (failedEvent.productId() != null) {
        MDC.put(MDC_PRODUCT_ID, failedEvent.productId());
      }
      if (failedEvent.locale() != null) {
        MDC.put(MDC_LOCALE, failedEvent.locale());
      }
    }

    try {
      String resolvedTopic = topic != null ? topic : (record != null ? record.topic() : "unknown");
      String resolvedKey = key != null ? key : (record != null ? record.key() : null);
      long resolvedOffset = offset != null ? offset : (record != null ? record.offset() : -1L);
      int partition = record != null ? record.partition() : -1;

      boolean hasDeserializationError =
          record != null && record.headers().lastHeader("springDeserializerExceptionValue") != null;

      String payloadSummary;
      if (failedEvent != null) {
        payloadSummary =
            "ProductUpdatedEvent[eventId=%s, productId=%s]"
                .formatted(failedEvent.eventId(), failedEvent.productId());
      } else if (value instanceof String rawPayload) {
        payloadSummary = "RawPayload[length=%d]".formatted(rawPayload.length());
      } else if (value != null) {
        payloadSummary = value.getClass().getSimpleName();
      } else if (hasDeserializationError) {
        payloadSummary = "<deserialization-error-poison-pill>";
      } else {
        payloadSummary = "<null>";
      }

      String resolvedExceptionFqcn =
          resolveHeader(
              dltExceptionFqcn,
              record,
              KafkaHeaders.DLT_EXCEPTION_FQCN,
              KafkaHeaders.EXCEPTION_FQCN);
      String resolvedExceptionMessage =
          resolveHeader(
              dltExceptionMessage,
              record,
              KafkaHeaders.DLT_EXCEPTION_MESSAGE,
              KafkaHeaders.EXCEPTION_MESSAGE);

      seoMetrics.recordEventDlt(resolvedTopic, resolvedExceptionFqcn);

      log.error(
          "Routed message to DLT topic={} partition={} offset={} key={} payload={} exceptionType={} reason={}",
          resolvedTopic,
          partition,
          resolvedOffset,
          resolvedKey,
          payloadSummary,
          resolvedExceptionFqcn,
          resolvedExceptionMessage);
    } catch (RuntimeException ex) {
      log.error("Unexpected error while logging DLT record", ex);
    } finally {
      clearMdc();
    }
  }

  private static String blankToNull(String value) {
    return value == null || value.isBlank() ? null : value.trim();
  }

  private static String extractCorrelationId(
      ConsumerRecord<String, ?> record, ProductUpdatedEvent event) {
    if (record != null) {
      org.apache.kafka.common.header.Header header =
          record.headers().lastHeader(CorrelationIdFilter.HEADER_NAME);
      if (header != null && header.value() != null) {
        return CorrelationIdFilter.resolveOrGenerate(
            new String(header.value(), StandardCharsets.UTF_8));
      }
    }
    if (event != null && event.correlationId() != null) {
      return event.correlationId().toString();
    }
    return "unknown";
  }

  private static void clearMdc() {
    MDC.remove(CorrelationIdFilter.MDC_KEY);
    MDC.remove(MDC_EVENT_ID);
    MDC.remove(MDC_PRODUCT_ID);
    MDC.remove(MDC_LOCALE);
  }

  private static String resolveHeader(
      String injectedValue,
      ConsumerRecord<String, Object> record,
      String primaryHeader,
      String fallbackHeader) {
    if (injectedValue != null && !injectedValue.isBlank()) {
      return injectedValue;
    }
    if (record != null) {
      org.apache.kafka.common.header.Header primary = record.headers().lastHeader(primaryHeader);
      if (primary != null && primary.value() != null) {
        return new String(primary.value(), StandardCharsets.UTF_8);
      }
      org.apache.kafka.common.header.Header fallback = record.headers().lastHeader(fallbackHeader);
      if (fallback != null && fallback.value() != null) {
        return new String(fallback.value(), StandardCharsets.UTF_8);
      }
    }
    return "unknown";
  }
}
