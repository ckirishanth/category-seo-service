package com.krishlab.categoryseo.category;

import com.krishlab.categoryseo.seo.ETagSupport;
import com.krishlab.categoryseo.seo.HreflangAlternate;
import com.krishlab.categoryseo.seo.LocaleAlternateProjection;
import com.krishlab.categoryseo.seo.LocaleSupport;
import com.krishlab.categoryseo.seo.SeoLookupProperties;
import com.krishlab.categoryseo.seo.SeoProperties;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import java.text.Normalizer;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Service
@RequiredArgsConstructor
@EnableConfigurationProperties({SeoProperties.class, SeoLookupProperties.class})
public class CategorySeoService {

  private static final int MAX_SLUG_LENGTH = 255;
  private static final int MAX_META_DESCRIPTION_LENGTH = 160;
  private static final int MAX_INTRO_LENGTH = 500;

  private final CategorySeoPageRepository repository;
  private final SeoProperties seoProperties;
  private final SeoLookupProperties lookupProperties;
  private final JsonMapper jsonMapper;

  @Schema(description = "Inbound category SEO update request")
  public record CategoryUpdateRequest(
      @Schema(description = "Supported market locale", example = "de_DE") @NotBlank String locale,
      @Schema(description = "Category identifier", example = "kleider") @NotBlank String categoryId,
      @Schema(description = "Optional parent category identifier", example = "damen")
          String parentCategoryId,
      @Schema(description = "Display name of the category", example = "Sommerkleider") @NotBlank
          String name,
      @Schema(
              description = "Optional raw slug or path; facet/filter query parameters are stripped",
              example = "sommerkleider?color=red&sort=price")
          String rawSlugOrPath,
      @Schema(description = "Optional featured item labels for ItemList JSON-LD")
          List<CategoryListItem> items,
      @Schema(description = "Whether the category is active", example = "true") boolean active,
      @Schema(description = "Strictly increasing event version", example = "1") @Positive
          long eventVersion) {

    public CategoryUpdateRequest {
      items = items == null ? null : List.copyOf(items);
    }
  }

  @Schema(description = "Lightweight category item summary for ItemList JSON-LD")
  public record CategoryListItem(
      @Schema(description = "Item display name", example = "Sommerkleid mit Blütenmuster")
          String name,
      @Schema(
              description = "Canonical item URL",
              example = "https://www.krishlab.de/de/produkt/sommerkleid-mit-bluetenmuster-945120")
          String url) {}

  @Schema(description = "Result of upserting a category SEO page")
  public record CategoryUpsertResult(
      @Schema(description = "UPSERTED or STALE_IGNORED", example = "UPSERTED") String status,
      @Schema(description = "Market locale code", example = "de_DE") String locale,
      @Schema(description = "Category identifier", example = "kleider") String categoryId,
      @Schema(description = "Accepted event version", example = "1") long eventVersion,
      @Schema(description = "Canonical category URL without facet/filter query parameters")
          String canonicalUrl) {}

  public record CategoryLookupResult(CategorySeoResponse body, String eTag, Instant lastModified) {}

  @Transactional
  public CategoryUpsertResult upsert(CategoryUpdateRequest request) {
    if (!LocaleSupport.isSupported(request.locale())) {
      throw new IllegalArgumentException("Unsupported locale=" + request.locale());
    }
    String cleanSlug =
        buildCanonicalSlug(
            request.rawSlugOrPath() != null && !request.rawSlugOrPath().isBlank()
                ? request.rawSlugOrPath()
                : request.name(),
            request.categoryId());
    String canonicalUrl = buildCanonicalUrl(request.locale(), cleanSlug);
    String title = buildTitle(request.name());
    String h1 = request.name().trim();
    String intro = buildIntroDescription(h1, request.parentCategoryId());
    String metaDescription = buildMetaDescription(h1);
    JsonNode jsonLd =
        buildJsonLd(
            request.locale(), h1, canonicalUrl, request.parentCategoryId(), request.items());
    Instant now = Instant.now();

    int affected =
        repository.upsertIfNewer(
            request.locale(),
            request.categoryId(),
            blankToNull(request.parentCategoryId()),
            title,
            h1,
            intro,
            cleanSlug,
            canonicalUrl,
            metaDescription,
            jsonLd.toString(),
            request.active(),
            request.eventVersion(),
            UUID.randomUUID(),
            now);

    return new CategoryUpsertResult(
        affected > 0 ? "UPSERTED" : "STALE_IGNORED",
        request.locale(),
        request.categoryId(),
        request.eventVersion(),
        canonicalUrl);
  }

  public CategoryLookupResult findByLocaleAndCategoryId(String locale, String categoryId) {
    CategorySeoPage page =
        repository
            .findById(new CategorySeoPageId(locale, categoryId))
            .orElseThrow(() -> new CategorySeoNotFoundException(locale, categoryId));

    List<HreflangAlternate> alternates =
        page.isActive()
            ? toAlternates(repository.findActiveAlternatesByCategoryId(categoryId))
            : List.of();

    String eTag =
        ETagSupport.computeStrongETag(
            "cat:" + page.getId().locale(),
            page.getId().categoryId(),
            page.getLastEventVersion(),
            page.getUpdatedAt(),
            lookupProperties.etagVersion());
    Instant lastModified = page.getUpdatedAt().truncatedTo(ChronoUnit.SECONDS);

    return new CategoryLookupResult(CategorySeoResponse.from(page, alternates), eTag, lastModified);
  }

  public String buildCanonicalSlug(String rawInput, String categoryId) {
    // Strip query string and fragment so facet/filter parameters never leak into canonical URLs
    String stripped = rawInput == null ? "" : rawInput.split("[?#]", 2)[0];
    String normalized = transliterate(stripped);
    String slug = slugify(normalized);
    if (slug.isBlank()) {
      slug = slugify(transliterate(categoryId));
    }
    if (slug.isBlank()) {
      throw new IllegalArgumentException("Category cannot produce a valid canonical slug");
    }
    if (slug.length() > MAX_SLUG_LENGTH) {
      slug = slug.substring(0, MAX_SLUG_LENGTH).replaceAll("-+$", "");
    }
    return slug;
  }

  public String buildCanonicalUrl(String locale, String canonicalSlug) {
    String marketPrefix = LocaleSupport.toMarketPrefix(locale);
    String cleanSlug = canonicalSlug.split("[?#]", 2)[0].replaceAll("^/+", "");
    return "%s/%s/kategorie/%s"
        .formatted(seoProperties.baseUrl().replaceAll("/+$", ""), marketPrefix, cleanSlug);
  }

  public String buildTitle(String categoryName) {
    return "%s online kaufen | %s".formatted(categoryName.trim(), seoProperties.brandName());
  }

  public String buildIntroDescription(String h1, String parentCategoryId) {
    String raw;
    if (parentCategoryId != null && !parentCategoryId.isBlank()) {
      raw =
          "Entdecke %s in der Oberkategorie %s bei %s – ausgewählte Artikel übersichtlich sortiert."
              .formatted(h1, parentCategoryId.trim(), seoProperties.brandName());
    } else {
      raw =
          "Entdecke %s bei %s – ausgewählte Artikel übersichtlich nach Kategorie."
              .formatted(h1, seoProperties.brandName());
    }
    return raw.length() <= MAX_INTRO_LENGTH ? raw : raw.substring(0, MAX_INTRO_LENGTH - 3) + "...";
  }

  public String buildMetaDescription(String h1) {
    String raw =
        "%s – aktuelle Auswahl jetzt in der Kategorie bei %s entdecken."
            .formatted(h1, seoProperties.brandName());
    return raw.length() <= MAX_META_DESCRIPTION_LENGTH
        ? raw
        : raw.substring(0, MAX_META_DESCRIPTION_LENGTH - 3) + "...";
  }

  /**
   * Builds Schema.org {@code BreadcrumbList} + {@code ItemList} JSON-LD inside a {@code @graph}.
   * Intentionally never emits {@code Product} schema on category pages.
   */
  public JsonNode buildJsonLd(
      String locale,
      String categoryName,
      String canonicalUrl,
      String parentCategoryId,
      List<CategoryListItem> items) {
    String base = seoProperties.baseUrl().replaceAll("/+$", "");
    String marketPrefix = LocaleSupport.toMarketPrefix(locale);

    List<Map<String, Object>> breadcrumbs = new ArrayList<>();
    int pos = 1;
    breadcrumbs.add(breadcrumbItem(pos++, "Home", "%s/%s".formatted(base, marketPrefix)));
    if (parentCategoryId != null && !parentCategoryId.isBlank()) {
      String parentSlug = slugify(transliterate(parentCategoryId));
      breadcrumbs.add(
          breadcrumbItem(
              pos++,
              parentCategoryId.trim(),
              "%s/%s/kategorie/%s".formatted(base, marketPrefix, parentSlug)));
    }
    breadcrumbs.add(breadcrumbItem(pos, categoryName, canonicalUrl));

    Map<String, Object> breadcrumbList = new LinkedHashMap<>();
    breadcrumbList.put("@type", "BreadcrumbList");
    breadcrumbList.put("itemListElement", breadcrumbs);

    List<Map<String, Object>> itemElements = new ArrayList<>();
    if (items != null) {
      int itemPos = 1;
      for (CategoryListItem item : items) {
        if (item == null || item.name() == null || item.url() == null) {
          continue;
        }
        Map<String, Object> listItem = new LinkedHashMap<>();
        listItem.put("@type", "ListItem");
        listItem.put("position", itemPos++);
        listItem.put("name", item.name());
        listItem.put("url", item.url());
        itemElements.add(listItem);
      }
    }

    Map<String, Object> itemList = new LinkedHashMap<>();
    itemList.put("@type", "ItemList");
    itemList.put("name", categoryName);
    itemList.put("url", canonicalUrl);
    itemList.put("numberOfItems", itemElements.size());
    itemList.put("itemListElement", itemElements);

    Map<String, Object> graph = new LinkedHashMap<>();
    graph.put("@context", "https://schema.org/");
    graph.put("@graph", List.of(breadcrumbList, itemList));

    return jsonMapper.valueToTree(graph);
  }

  private static Map<String, Object> breadcrumbItem(int position, String name, String itemUrl) {
    Map<String, Object> entry = new LinkedHashMap<>();
    entry.put("@type", "ListItem");
    entry.put("position", position);
    entry.put("name", name);
    entry.put("item", itemUrl);
    return entry;
  }

  private static List<HreflangAlternate> toAlternates(List<LocaleAlternateProjection> rows) {
    return rows.stream()
        .map(row ->
            new HreflangAlternate(LocaleSupport.toHreflang(row.locale()), row.canonicalUrl()))
        .sorted(Comparator.comparing(HreflangAlternate::hreflang))
        .toList();
  }

  private static String transliterate(String value) {
    return value
        .toLowerCase(Locale.ROOT)
        .replace("ä", "ae")
        .replace("ö", "oe")
        .replace("ü", "ue")
        .replace("ß", "ss");
  }

  private static String slugify(String value) {
    return Normalizer.normalize(value, Normalizer.Form.NFD)
        .replaceAll("\\p{M}", "")
        .replaceAll("[^a-z0-9]+", "-")
        .replaceAll("^-|-$", "");
  }

  private static String blankToNull(String value) {
    return value == null || value.isBlank() ? null : value.trim();
  }
}
