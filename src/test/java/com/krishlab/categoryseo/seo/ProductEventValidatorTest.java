package com.krishlab.categoryseo.seo;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.krishlab.categoryseo.catalog.ProductUpdatedEvent;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ProductEventValidatorTest {

  private final ProductEventValidator validator = new ProductEventValidator();

  @ParameterizedTest
  @ValueSource(strings = {"de_DE", "at_AT", "ch_DE", "fr_FR", "nl_NL"})
  void validEventsForSupportedLocalesPass(String locale) {
    ProductUpdatedEvent event =
        validEvent(locale, "945120", "Sommerkleid", new BigDecimal("29.99"), 1L);

    assertThatCode(() -> validator.validate(event)).doesNotThrowAnyException();
  }

  @Test
  void nullEventThrowsIllegalArgumentException() {
    assertThatThrownBy(() -> validator.validate(null))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("must not be null");
  }

  @Test
  void missingMetadataThrowsIllegalArgumentException() {
    ProductUpdatedEvent missingEventId =
        new ProductUpdatedEvent(
            null,
            UUID.randomUUID(),
            1,
            "de_DE",
            "945120",
            "kleider",
            "Sommerkleid",
            BigDecimal.TEN,
            true,
            1L,
            Instant.now());

    assertThatThrownBy(() -> validator.validate(missingEventId))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("Event metadata");
  }

  @Test
  void unsupportedSchemaVersionThrowsIllegalArgumentException() {
    ProductUpdatedEvent event =
        new ProductUpdatedEvent(
            UUID.randomUUID(),
            UUID.randomUUID(),
            99,
            "de_DE",
            "945120",
            "kleider",
            "Sommerkleid",
            BigDecimal.TEN,
            true,
            1L,
            Instant.now());

    assertThatThrownBy(() -> validator.validate(event))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("schemaVersion");
  }

  @Test
  void unsupportedLocaleThrowsIllegalArgumentException() {
    ProductUpdatedEvent event = validEvent("es_ES", "945120", "Sommerkleid", BigDecimal.TEN, 1L);

    assertThatThrownBy(() -> validator.validate(event))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("Unsupported locale");
  }

  @Test
  void blankProductIdThrowsIllegalArgumentException() {
    ProductUpdatedEvent event = validEvent("de_DE", "  ", "Sommerkleid", BigDecimal.TEN, 1L);

    assertThatThrownBy(() -> validator.validate(event))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("productId");
  }

  @Test
  void tooLongProductIdThrowsIllegalArgumentException() {
    ProductUpdatedEvent event =
        validEvent("de_DE", "x".repeat(65), "Sommerkleid", BigDecimal.TEN, 1L);

    assertThatThrownBy(() -> validator.validate(event))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("exceeds max length");
  }

  @Test
  void negativePriceOrNonPositiveVersionThrowsIllegalArgumentException() {
    ProductUpdatedEvent negativePrice =
        validEvent("de_DE", "945120", "Sommerkleid", new BigDecimal("-0.01"), 1L);
    ProductUpdatedEvent invalidVersion =
        validEvent("de_DE", "945120", "Sommerkleid", BigDecimal.TEN, 0L);

    assertThatThrownBy(() -> validator.validate(negativePrice))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("Price");
    assertThatThrownBy(() -> validator.validate(invalidVersion))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("eventVersion");
  }

  private static ProductUpdatedEvent validEvent(
      String locale, String productId, String title, BigDecimal price, long eventVersion) {
    return new ProductUpdatedEvent(
        UUID.randomUUID(),
        UUID.randomUUID(),
        ProductUpdatedEvent.CURRENT_SCHEMA_VERSION,
        locale,
        productId,
        "kleider",
        title,
        price,
        true,
        eventVersion,
        Instant.now());
  }
}
