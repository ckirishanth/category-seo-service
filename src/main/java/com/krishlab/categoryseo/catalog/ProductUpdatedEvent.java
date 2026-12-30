package com.krishlab.categoryseo.catalog;

import com.krishlab.categoryseo.seo.LocaleSupport;
import com.krishlab.categoryseo.seo.ProductLifecycleStatus;
import jakarta.annotation.Nonnull;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record ProductUpdatedEvent(
    @NotNull UUID eventId,
    @NotNull UUID correlationId,
    @Positive int schemaVersion,
    @NotBlank String locale,
    @NotBlank String productId,
    @NotBlank String categoryId,
    @NotBlank String title,
    @NotNull @DecimalMin("0.00") BigDecimal price,
    boolean inStock,
    @Positive long eventVersion,
    @NotNull Instant occurredAt,
    ProductLifecycleStatus lifecycleStatus,
    String brand,
    String gtin,
    String mpn,
    String currency) {
  public static final int CURRENT_SCHEMA_VERSION = 1;

  /** Backward-compatible constructor preserving the original 11-field contract. */
  public ProductUpdatedEvent(
      UUID eventId,
      UUID correlationId,
      int schemaVersion,
      String locale,
      String productId,
      String categoryId,
      String title,
      BigDecimal price,
      boolean inStock,
      long eventVersion,
      Instant occurredAt) {
    this(
        eventId,
        correlationId,
        schemaVersion,
        locale,
        productId,
        categoryId,
        title,
        price,
        inStock,
        eventVersion,
        occurredAt,
        null,
        null,
        null,
        null,
        null);
  }

  @Nonnull
  public ProductLifecycleStatus effectiveLifecycleStatus() {
    return lifecycleStatus != null ? lifecycleStatus : ProductLifecycleStatus.fromInStock(inStock);
  }

  public boolean effectiveInStock() {
    return effectiveLifecycleStatus().isInStock();
  }

  public String effectiveCurrency() {
    if (currency != null && !currency.isBlank()) {
      return currency.trim().toUpperCase(java.util.Locale.ROOT);
    }
    return LocaleSupport.defaultCurrency(locale);
  }
}
