package com.krishlab.categoryseo.seo;

import static org.assertj.core.api.Assertions.assertThat;

import com.krishlab.categoryseo.catalog.ProductUpdatedEvent;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class SeoGeneratorServiceTest {

  private SeoGeneratorService service;

  @BeforeEach
  void setUp() {
    service =
        new SeoGeneratorService(
            new SeoProperties("https://www.krishlab.de", "krishlab"), JsonMapper.builder().build());
  }

  @Test
  void buildCanonicalSlugTransliteratesGermanUmlautsAndEszett() {
    ProductUpdatedEvent event = sampleEvent("de_DE", "SKU-945", "Große Bäder-Öko-Blüten", true);

    String slug = service.buildCanonicalSlug(event);

    assertThat(slug).isEqualTo("grosse-baeder-oeko-blueten-sku-945");
  }

  @Test
  void buildCanonicalSlugTruncatesWithin255Characters() {
    String longTitle = "Sommerkleid ".repeat(30);
    ProductUpdatedEvent event = sampleEvent("de_DE", "945120", longTitle, true);

    String slug = service.buildCanonicalSlug(event);

    assertThat(slug.length()).isLessThanOrEqualTo(255);
    assertThat(slug).endsWith("-945120");
  }

  @Test
  void buildCanonicalUrlUsesCountryPrefixFromLocale() {
    String urlDe = service.buildCanonicalUrl("de_DE", "sommerkleid-945120");
    String urlAt = service.buildCanonicalUrl("at_AT", "sommerkleid-945120");

    assertThat(urlDe).isEqualTo("https://www.krishlab.de/de/produkt/sommerkleid-945120");
    assertThat(urlAt).isEqualTo("https://www.krishlab.de/at/produkt/sommerkleid-945120");
  }

  @Test
  void buildMetaDescriptionUsesConfiguredBrandNameAndEnforcesMaxLength() {
    ProductUpdatedEvent shortEvent = sampleEvent("de_DE", "945120", "Sommerkleid", true);
    String shortMeta = service.buildMetaDescription(shortEvent);

    assertThat(shortMeta)
        .isEqualTo("Sommerkleid in der Kategorie kleider – jetzt online entdecken bei krishlab.");

    String longTitle = "Sehr langes Sommerkleid mit floralem Muster ".repeat(5);
    ProductUpdatedEvent longEvent = sampleEvent("de_DE", "945120", longTitle, true);
    String truncatedMeta = service.buildMetaDescription(longEvent);

    assertThat(truncatedMeta).hasSize(160);
    assertThat(truncatedMeta).endsWith("...");
  }

  @Test
  void buildJsonLdIncludesInStockAndOutOfStockSchemaAvailability() {
    ProductUpdatedEvent inStock = sampleEvent("de_DE", "945120", "Sommerkleid", true);
    JsonNode inStockJson =
        service.buildJsonLd(inStock, "https://www.krishlab.de/de/produkt/sommerkleid-945120");

    assertThat(inStockJson.get("@context").asString()).isEqualTo("https://schema.org/");
    assertThat(inStockJson.get("@type").asString()).isEqualTo("Product");
    assertThat(inStockJson.get("sku").asString()).isEqualTo("945120");
    assertThat(inStockJson.get("offers").get("priceCurrency").asString()).isEqualTo("EUR");
    assertThat(inStockJson.get("offers").get("price").asString()).isEqualTo("39.99");
    assertThat(inStockJson.get("offers").get("availability").asString())
        .isEqualTo("https://schema.org/InStock");

    ProductUpdatedEvent outOfStock = sampleEvent("de_DE", "945120", "Sommerkleid", false);
    JsonNode outOfStockJson =
        service.buildJsonLd(outOfStock, "https://www.krishlab.de/de/produkt/sommerkleid-945120");

    assertThat(outOfStockJson.get("offers").get("availability").asString())
        .isEqualTo("https://schema.org/OutOfStock");
  }

  @Test
  void buildJsonLdSupportsDiscontinuedBrandGtinMpnAndCurrency() {
    ProductUpdatedEvent enriched =
        new ProductUpdatedEvent(
            UUID.randomUUID(),
            UUID.randomUUID(),
            ProductUpdatedEvent.CURRENT_SCHEMA_VERSION,
            "ch_DE",
            "945999",
            "kleider",
            "Auslaufmodell Kleid",
            new BigDecimal("79.90"),
            true, // overridden by explicit DISCONTINUED lifecycleStatus
            3L,
            Instant.now(),
            ProductLifecycleStatus.DISCONTINUED,
            "krishlab Studio",
            "4006381333931",
            "KL-945999",
            null);

    JsonNode json =
        service.buildJsonLd(
            enriched, "https://www.krishlab.de/ch/produkt/auslaufmodell-kleid-945999");

    assertThat(json.get("offers").get("availability").asString())
        .isEqualTo("https://schema.org/Discontinued");
    assertThat(json.get("offers").get("priceCurrency").asString()).isEqualTo("CHF");
    assertThat(json.get("brand").get("@type").asString()).isEqualTo("Brand");
    assertThat(json.get("brand").get("name").asString()).isEqualTo("krishlab Studio");
    assertThat(json.get("gtin").asString()).isEqualTo("4006381333931");
    assertThat(json.get("mpn").asString()).isEqualTo("KL-945999");
  }

  private static ProductUpdatedEvent sampleEvent(
      String locale, String productId, String title, boolean inStock) {
    return new ProductUpdatedEvent(
        UUID.randomUUID(),
        UUID.randomUUID(),
        ProductUpdatedEvent.CURRENT_SCHEMA_VERSION,
        locale,
        productId,
        "kleider",
        title,
        new BigDecimal("39.99"),
        inStock,
        1L,
        Instant.now());
  }
}
