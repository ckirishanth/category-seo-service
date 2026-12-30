package com.krishlab.categoryseo.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.krishlab.categoryseo.catalog.ProductUpdatedEvent;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.junit.jupiter.api.Test;

class DltAwareValueSerializerTest {

  @Test
  void passesRawBytesThroughWithoutTypeIdHeader() {
    try (DltAwareValueSerializer serializer = new DltAwareValueSerializer()) {
      byte[] poisonPill = "{not-json".getBytes(StandardCharsets.UTF_8);
      RecordHeaders headers = new RecordHeaders();

      byte[] result = serializer.serialize("catalog.products.updated.dlt", headers, poisonPill);

      assertThat(result).isSameAs(poisonPill);
      assertThat(headers.lastHeader("__TypeId__")).isNull();
    }
  }

  @Test
  void serializesDomainEventAsJson() {
    try (DltAwareValueSerializer serializer = new DltAwareValueSerializer()) {
      ProductUpdatedEvent event =
          new ProductUpdatedEvent(
              UUID.randomUUID(),
              UUID.randomUUID(),
              ProductUpdatedEvent.CURRENT_SCHEMA_VERSION,
              "de_DE",
              "sku-42",
              "kleider",
              "Sommerkleid",
              new BigDecimal("49.99"),
              true,
              1L,
              Instant.parse("2026-12-21T12:00:00Z"));
      RecordHeaders headers = new RecordHeaders();

      byte[] bytes = serializer.serialize("catalog.products.updated", headers, event);
      String json = new String(bytes, StandardCharsets.UTF_8);

      assertThat(json)
          .contains("\"productId\":\"sku-42\"")
          .contains("\"locale\":\"de_DE\"")
          .contains("\"title\":\"Sommerkleid\"");
    }
  }
}
