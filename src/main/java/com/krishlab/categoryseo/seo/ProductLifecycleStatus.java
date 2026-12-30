package com.krishlab.categoryseo.seo;

/** Lifecycle and Schema.org availability state for a product SEO page. */
public enum ProductLifecycleStatus {
  IN_STOCK("https://schema.org/InStock"),
  OUT_OF_STOCK("https://schema.org/OutOfStock"),
  DISCONTINUED("https://schema.org/Discontinued");

  private final String schemaAvailabilityUrl;

  ProductLifecycleStatus(String schemaAvailabilityUrl) {
    this.schemaAvailabilityUrl = schemaAvailabilityUrl;
  }

  public String schemaAvailabilityUrl() {
    return schemaAvailabilityUrl;
  }

  public boolean isInStock() {
    return this == IN_STOCK;
  }

  public boolean isIndexable(boolean includeOutOfStock) {
    return switch (this) {
      case IN_STOCK -> true;
      case OUT_OF_STOCK -> includeOutOfStock;
      case DISCONTINUED -> false;
    };
  }

  public static ProductLifecycleStatus fromInStock(boolean inStock) {
    return inStock ? IN_STOCK : OUT_OF_STOCK;
  }
}
