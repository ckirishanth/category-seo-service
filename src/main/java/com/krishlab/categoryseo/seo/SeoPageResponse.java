package com.krishlab.categoryseo.seo;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import tools.jackson.databind.JsonNode;

@Schema(description = "Pre-computed SEO metadata and Schema.org Product JSON-LD for a product page")
public record SeoPageResponse(
    @Schema(description = "Market locale code", example = "de_DE") String locale,
    @Schema(description = "Product SKU / identifier", example = "945120") String productId,
    @Schema(
            description = "Canonical storefront URL",
            example = "https://www.krishlab.de/de/produkt/sommerkleid-mit-bluetenmuster-945120")
        String canonicalUrl,
    @Schema(
            description = "SEO meta description (max 160 chars)",
            example =
                "Sommerkleid mit Blütenmuster in der Kategorie kleider – jetzt online entdecken bei krishlab.")
        String metaDescription,
    @Schema(description = "Whether the product is currently in stock", example = "true")
        boolean inStock,
    @Schema(description = "Product lifecycle / availability status", example = "IN_STOCK")
        ProductLifecycleStatus lifecycleStatus,
    @Schema(description = "Optional product brand", example = "krishlab") String brand,
    @Schema(description = "Optional GTIN/EAN identifier", example = "4006381333931") String gtin,
    @Schema(description = "Optional Manufacturer Part Number", example = "KL-945120") String mpn,
    @Schema(description = "ISO 4217 currency code", example = "EUR") String currency,
    @Schema(
            description = "Whether the page is indexable under the active sitemap policy",
            example = "true")
        boolean indexable,
    @Schema(description = "Schema.org Product JSON-LD payload") JsonNode jsonLd,
    @Schema(
            description =
                "Reciprocal hreflang alternates across indexable locales (empty if non-indexable)")
        List<HreflangAlternate> alternates) {

  public SeoPageResponse {
    alternates = alternates == null ? List.of() : List.copyOf(alternates);
  }

  public static SeoPageResponse from(
      SeoPage entity, boolean includeOutOfStock, List<HreflangAlternate> alternates) {
    return new SeoPageResponse(
        entity.getId().locale(),
        entity.getId().productId(),
        entity.getCanonicalUrl(),
        entity.getMetaDescription(),
        entity.isInStock(),
        entity.getLifecycleStatus(),
        entity.getBrand(),
        entity.getGtin(),
        entity.getMpn(),
        entity.getCurrency(),
        entity.getLifecycleStatus().isIndexable(includeOutOfStock),
        entity.getJsonLd(),
        alternates);
  }
}
