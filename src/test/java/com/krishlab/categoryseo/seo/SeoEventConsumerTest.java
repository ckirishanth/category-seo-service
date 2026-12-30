package com.krishlab.categoryseo.seo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.krishlab.categoryseo.catalog.ProductUpdatedEvent;
import com.krishlab.categoryseo.config.CorrelationIdFilter;
import com.krishlab.categoryseo.config.SeoMetrics;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.kafka.support.KafkaHeaders;
import tools.jackson.databind.json.JsonMapper;

class SeoEventConsumerTest {

  private SeoPageRepository repository;
  private SeoRedirectRepository redirectRepository;
  private SimpleMeterRegistry registry;
  private SeoEventConsumer consumer;

  @BeforeEach
  void setUp() {
    repository = mock(SeoPageRepository.class);
    redirectRepository = mock(SeoRedirectRepository.class);
    registry = new SimpleMeterRegistry();
    SeoGeneratorService generator =
        new SeoGeneratorService(
            new SeoProperties("https://www.krishlab.de", "krishlab"), JsonMapper.builder().build());
    consumer =
        new SeoEventConsumer(
            new ProductEventValidator(),
            generator,
            repository,
            redirectRepository,
            new SeoMetrics(registry));
  }

  @Test
  void recordsUpsertedAndStaleOutcomesAndClearsMdc() {
    ProductUpdatedEvent event = sampleEvent("de_DE", "sku-1", 2L, "Sommerkleid");
    ConsumerRecord<String, ProductUpdatedEvent> record =
        new ConsumerRecord<>("catalog.products.updated", 0, 1L, "sku-1", event);
    record
        .headers()
        .add(CorrelationIdFilter.HEADER_NAME, "cid-from-header".getBytes(StandardCharsets.UTF_8));

    when(repository.findByIdForUpdate(new SeoPageId("de_DE", "sku-1")))
        .thenReturn(Optional.empty());
    when(repository.upsertIfNewer(
            anyString(),
            anyString(),
            anyString(),
            anyString(),
            anyString(),
            anyString(),
            anyString(),
            anyBoolean(),
            anyString(),
            any(),
            any(),
            any(),
            anyString(),
            anyLong(),
            any(),
            any()))
        .thenReturn(1)
        .thenReturn(0);

    consumer.onProductUpdated(record);
    consumer.onProductUpdated(record);

    assertThat(
            registry
                .counter(
                    SeoMetrics.CATALOG_EVENTS_CONSUMED, "locale", "de_DE", "outcome", "upserted")
                .count())
        .isEqualTo(1.0);
    assertThat(
            registry
                .counter(
                    SeoMetrics.CATALOG_EVENTS_CONSUMED,
                    "locale",
                    "de_DE",
                    "outcome",
                    "stale_ignored")
                .count())
        .isEqualTo(1.0);
    assertThat(
            registry
                .timer(SeoMetrics.CATALOG_EVENTS_PROCESSING_DURATION, "locale", "de_DE")
                .count())
        .isEqualTo(2L);
    assertThat(MDC.getCopyOfContextMap()).isNullOrEmpty();
  }

  @Test
  void recordsRedirectAndFlattensChainsWhenSlugChanges() {
    SeoPage existing =
        SeoPage.create(
            new SeoPageId("de_DE", "sku-1"),
            "kleider",
            "altes-kleid-sku-1",
            "https://www.krishlab.de/de/produkt/altes-kleid-sku-1",
            "Meta",
            JsonMapper.builder().build().readTree("{\"@type\":\"Product\"}"),
            true,
            1L,
            UUID.randomUUID(),
            Instant.now());

    when(repository.findByIdForUpdate(new SeoPageId("de_DE", "sku-1")))
        .thenReturn(Optional.of(existing));
    when(repository.upsertIfNewer(
            anyString(),
            anyString(),
            anyString(),
            anyString(),
            anyString(),
            anyString(),
            anyString(),
            anyBoolean(),
            anyString(),
            any(),
            any(),
            any(),
            anyString(),
            anyLong(),
            any(),
            any()))
        .thenReturn(1);

    ProductUpdatedEvent renamed = sampleEvent("de_DE", "sku-1", 2L, "Neues Kleid");
    consumer.onProductUpdated(
        new ConsumerRecord<>("catalog.products.updated", 0, 1L, "sku-1", renamed));

    verify(redirectRepository).deleteSelfRedirect("de_DE", "sku-1", "neues-kleid-sku-1");
    verify(redirectRepository)
        .upsertRedirect(
            eq("de_DE"),
            eq("altes-kleid-sku-1"),
            eq("neues-kleid-sku-1"),
            eq("sku-1"),
            eq("https://www.krishlab.de/de/produkt/neues-kleid-sku-1"),
            any());
    verify(redirectRepository)
        .flattenRedirectsForProduct(
            eq("de_DE"),
            eq("sku-1"),
            eq("neues-kleid-sku-1"),
            eq("https://www.krishlab.de/de/produkt/neues-kleid-sku-1"),
            any());
  }

  @Test
  void recordsValidationFailedAndRuntimeFailedOutcomes() {
    ProductUpdatedEvent badLocale = sampleEvent("xx_XX", "sku-2", 1L, "Sommerkleid");
    ConsumerRecord<String, ProductUpdatedEvent> badRecord =
        new ConsumerRecord<>("catalog.products.updated", 0, 2L, "sku-2", badLocale);

    assertThatThrownBy(() -> consumer.onProductUpdated(badRecord))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(
            registry
                .counter(
                    SeoMetrics.CATALOG_EVENTS_CONSUMED,
                    "locale",
                    "unknown",
                    "outcome",
                    "validation_failed")
                .count())
        .isEqualTo(1.0);

    ProductUpdatedEvent validEvent = sampleEvent("de_DE", "sku-3", 1L, "Sommerkleid");
    ConsumerRecord<String, ProductUpdatedEvent> failingRecord =
        new ConsumerRecord<>("catalog.products.updated", 0, 3L, "sku-3", validEvent);
    when(repository.findByIdForUpdate(new SeoPageId("de_DE", "sku-3")))
        .thenReturn(Optional.empty());
    when(repository.upsertIfNewer(
            anyString(),
            anyString(),
            anyString(),
            anyString(),
            anyString(),
            anyString(),
            anyString(),
            anyBoolean(),
            anyString(),
            any(),
            any(),
            any(),
            anyString(),
            anyLong(),
            any(),
            any()))
        .thenThrow(new IllegalStateException("db down"));

    assertThatThrownBy(() -> consumer.onProductUpdated(failingRecord))
        .isInstanceOf(IllegalStateException.class);
    assertThat(
            registry
                .counter(SeoMetrics.CATALOG_EVENTS_CONSUMED, "locale", "de_DE", "outcome", "failed")
                .count())
        .isEqualTo(1.0);
    assertThat(MDC.getCopyOfContextMap()).isNullOrEmpty();
  }

  @Test
  void dltHandlerIsNullSafeAndRecordsPoisonPillMetrics() {
    ConsumerRecord<String, Object> poisonRecord =
        new ConsumerRecord<>("catalog.products.updated.dlt", 0, 5L, "sku-bad", null);
    poisonRecord
        .headers()
        .add("springDeserializerExceptionValue", "bad".getBytes(StandardCharsets.UTF_8));
    poisonRecord
        .headers()
        .add(
            KafkaHeaders.DLT_EXCEPTION_FQCN,
            "org.springframework.kafka.support.serializer.DeserializationException"
                .getBytes(StandardCharsets.UTF_8));
    poisonRecord
        .headers()
        .add(CorrelationIdFilter.HEADER_NAME, "dlt-cid-1".getBytes(StandardCharsets.UTF_8));

    consumer.handleDeadLetter(poisonRecord, null, null, null, null, null);
    consumer.handleDeadLetter(null, "catalog.products.updated.dlt", "k", 1L, "boom", null);

    assertThat(
            registry
                .counter(
                    SeoMetrics.CATALOG_EVENTS_DLT,
                    "topic",
                    "catalog.products.updated.dlt",
                    "exception_type",
                    "DeserializationException")
                .count())
        .isEqualTo(1.0);
    assertThat(
            registry
                .counter(
                    SeoMetrics.CATALOG_EVENTS_DLT,
                    "topic",
                    "catalog.products.updated.dlt",
                    "exception_type",
                    "unknown")
                .count())
        .isEqualTo(1.0);
    assertThat(MDC.getCopyOfContextMap()).isNullOrEmpty();
  }

  private static ProductUpdatedEvent sampleEvent(
      String locale, String productId, long version, String title) {
    return new ProductUpdatedEvent(
        UUID.randomUUID(),
        UUID.randomUUID(),
        ProductUpdatedEvent.CURRENT_SCHEMA_VERSION,
        locale,
        productId,
        "kleider",
        title,
        new BigDecimal("29.99"),
        true,
        version,
        Instant.now());
  }
}
