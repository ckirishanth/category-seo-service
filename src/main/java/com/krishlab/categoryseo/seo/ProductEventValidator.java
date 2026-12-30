package com.krishlab.categoryseo.seo;

import com.krishlab.categoryseo.catalog.ProductUpdatedEvent;
import java.math.BigDecimal;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

@Component
public class ProductEventValidator {

  private static final int MAX_LOCALE_LENGTH = 10;
  private static final int MAX_ID_LENGTH = 64;
  private static final int MAX_TITLE_LENGTH = 500;
  private static final int MAX_BRAND_LENGTH = 120;
  private static final int MAX_GTIN_LENGTH = 32;
  private static final int MAX_MPN_LENGTH = 64;
  private static final Pattern ISO_CURRENCY_PATTERN = Pattern.compile("^[A-Za-z]{3}$");

  public static final Set<String> SUPPORTED_LOCALES = LocaleSupport.SUPPORTED_LOCALES;

  public void validate(ProductUpdatedEvent event) {
    if (event == null) {
      throw new IllegalArgumentException("ProductUpdatedEvent must not be null");
    }
    if (event.eventId() == null || event.correlationId() == null || event.occurredAt() == null) {
      throw new IllegalArgumentException(
          "Event metadata (eventId, correlationId, occurredAt) is required");
    }
    if (event.schemaVersion() != ProductUpdatedEvent.CURRENT_SCHEMA_VERSION) {
      throw new IllegalArgumentException("Unsupported schemaVersion=" + event.schemaVersion());
    }

    validateLocale(event.locale());
    requireIdentifier(event.productId(), "productId");
    requireIdentifier(event.categoryId(), "categoryId");

    if (event.title() == null || event.title().isBlank()) {
      throw new IllegalArgumentException(
          "Invalid product title for productId=" + event.productId());
    }

    if (event.title().length() > MAX_TITLE_LENGTH) {
      throw new IllegalArgumentException("Product title exceeds maximum length");
    }

    if (event.price() == null || event.price().compareTo(BigDecimal.ZERO) < 0) {
      throw new IllegalArgumentException(
          "Price must be non-negative for productId=" + event.productId());
    }

    if (event.eventVersion() <= 0) {
      throw new IllegalArgumentException(
          "eventVersion must be positive for productId=" + event.productId());
    }

    validateOptionalMaxLength(event.brand(), MAX_BRAND_LENGTH, "brand");
    validateOptionalMaxLength(event.gtin(), MAX_GTIN_LENGTH, "gtin");
    validateOptionalMaxLength(event.mpn(), MAX_MPN_LENGTH, "mpn");

    if (event.currency() != null
        && !event.currency().isBlank()
        && !ISO_CURRENCY_PATTERN.matcher(event.currency().trim()).matches()) {
      throw new IllegalArgumentException("currency must be a 3-letter ISO 4217 code");
    }
  }

  private void validateLocale(String locale) {
    if (locale == null || locale.isBlank() || locale.length() > MAX_LOCALE_LENGTH) {
      throw new IllegalArgumentException("Invalid locale length or blank value: " + locale);
    }
    if (!SUPPORTED_LOCALES.contains(locale)) {
      throw new IllegalArgumentException("Unsupported locale=" + locale);
    }
  }

  private void requireIdentifier(String value, String fieldName) {
    if (value == null || value.isBlank()) {
      throw new IllegalArgumentException(fieldName + " must not be blank");
    }
    if (value.length() > MAX_ID_LENGTH) {
      throw new IllegalArgumentException(fieldName + " exceeds max length of " + MAX_ID_LENGTH);
    }
  }

  private void validateOptionalMaxLength(String value, int maxLength, String fieldName) {
    if (value != null && value.length() > maxLength) {
      throw new IllegalArgumentException(fieldName + " exceeds max length of " + maxLength);
    }
  }
}
