package com.krishlab.categoryseo.seo;

import com.krishlab.categoryseo.catalog.ProductUpdatedEvent;
import java.text.Normalizer;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@RequiredArgsConstructor
@Service
@EnableConfigurationProperties(SeoProperties.class)
public class SeoGeneratorService {

  private static final int MAX_SLUG_LENGTH = 255;
  private static final int MAX_META_DESCRIPTION_LENGTH = 160;

  private final SeoProperties seoProperties;
  private final JsonMapper jsonMapper;

  public String buildCanonicalSlug(ProductUpdatedEvent event) {
    String normalizedTitle =
        event
            .title()
            .toLowerCase(Locale.ROOT)
            .replace("ä", "ae")
            .replace("ö", "oe")
            .replace("ü", "ue")
            .replace("ß", "ss");

    String titleSlug =
        Normalizer.normalize(normalizedTitle, Normalizer.Form.NFD)
            .replaceAll("\\p{M}", "")
            .replaceAll("[^a-z0-9]+", "-")
            .replaceAll("^-|-$", "");

    String productIdSlug =
        event
            .productId()
            .toLowerCase(Locale.ROOT)
            .replaceAll("[^a-z0-9]+", "-")
            .replaceAll("^-|-$", "");

    if (productIdSlug.isBlank()) {
      throw new IllegalArgumentException("Product ID cannot produce a valid slug");
    }

    String prefix = titleSlug.isBlank() ? "produkt" : titleSlug;
    String suffix = "-" + productIdSlug;

    int maxPrefixLength = MAX_SLUG_LENGTH - suffix.length();

    if (maxPrefixLength <= 0) {
      throw new IllegalArgumentException("Product ID is too long for canonical slug");
    }

    if (prefix.length() > maxPrefixLength) {
      prefix = prefix.substring(0, maxPrefixLength).replaceAll("-+$", "");
    }

    return prefix + suffix;
  }

  public String buildCanonicalUrl(String locale, String canonicalSlug) {
    String marketPrefix = LocaleSupport.toMarketPrefix(locale);
    return "%s/%s/produkt/%s"
        .formatted(seoProperties.baseUrl().replaceAll("/+$", ""), marketPrefix, canonicalSlug);
  }

  public String buildMetaDescription(ProductUpdatedEvent event) {
    String raw =
        "%s in der Kategorie %s – jetzt online entdecken bei %s."
            .formatted(event.title(), event.categoryId(), seoProperties.brandName());
    return raw.length() <= MAX_META_DESCRIPTION_LENGTH
        ? raw
        : raw.substring(0, MAX_META_DESCRIPTION_LENGTH - 3) + "...";
  }

  public JsonNode buildJsonLd(ProductUpdatedEvent event, String canonicalUrl) {
    ProductLifecycleStatus status = event.effectiveLifecycleStatus();
    String currency = event.effectiveCurrency();

    Map<String, Object> offer = new LinkedHashMap<>();
    offer.put("@type", "Offer");
    offer.put("priceCurrency", currency);
    offer.put("price", event.price().toPlainString());
    offer.put("availability", status.schemaAvailabilityUrl());

    Map<String, Object> schema = new LinkedHashMap<>();
    schema.put("@context", "https://schema.org/");
    schema.put("@type", "Product");
    schema.put("name", event.title());
    schema.put("sku", event.productId());
    schema.put("category", event.categoryId());
    schema.put("url", canonicalUrl);

    if (event.brand() != null && !event.brand().isBlank()) {
      Map<String, Object> brandNode = new LinkedHashMap<>();
      brandNode.put("@type", "Brand");
      brandNode.put("name", event.brand().trim());
      schema.put("brand", brandNode);
    }
    if (event.gtin() != null && !event.gtin().isBlank()) {
      schema.put("gtin", event.gtin().trim());
    }
    if (event.mpn() != null && !event.mpn().isBlank()) {
      schema.put("mpn", event.mpn().trim());
    }

    schema.put("offers", offer);

    return jsonMapper.valueToTree(schema);
  }
}
