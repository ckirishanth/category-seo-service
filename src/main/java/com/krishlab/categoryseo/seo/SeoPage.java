package com.krishlab.categoryseo.seo;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import tools.jackson.databind.JsonNode;

@Entity
@Table(
    name = "seo_pages",
    uniqueConstraints = {
      @UniqueConstraint(
          name = "uq_seo_pages_locale_slug",
          columnNames = {"locale", "canonical_slug"})
    })
@Getter
public class SeoPage {

  @EmbeddedId private SeoPageId id;

  @Column(name = "category_id", length = 64, nullable = false)
  private String categoryId;

  @Column(name = "canonical_slug", length = 255, nullable = false)
  private String canonicalSlug;

  @Column(name = "canonical_url", length = 512, nullable = false)
  private String canonicalUrl;

  @Column(name = "meta_description", length = 160, nullable = false)
  private String metaDescription;

  @Getter(AccessLevel.NONE)
  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "json_ld", columnDefinition = "jsonb", nullable = false)
  private JsonNode jsonLd;

  @Column(name = "in_stock", nullable = false)
  private boolean inStock = true;

  @Enumerated(EnumType.STRING)
  @Column(name = "lifecycle_status", length = 20, nullable = false)
  private ProductLifecycleStatus lifecycleStatus = ProductLifecycleStatus.IN_STOCK;

  @Column(name = "brand", length = 120)
  private String brand;

  @Column(name = "gtin", length = 32)
  private String gtin;

  @Column(name = "mpn", length = 64)
  private String mpn;

  @Column(name = "currency", length = 3, nullable = false)
  private String currency = "EUR";

  @Column(name = "last_event_version", nullable = false)
  private long lastEventVersion;

  @Column(name = "last_event_id", nullable = false)
  private UUID lastEventId;

  @Column(name = "sitemap_dirty", nullable = false)
  private boolean sitemapDirty;

  @Version
  @Column(name = "version", nullable = false)
  private Long version;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  protected SeoPage() {}

  private SeoPage(
      SeoPageId id,
      String categoryId,
      String canonicalSlug,
      String canonicalUrl,
      String metaDescription,
      JsonNode jsonLd,
      boolean inStock,
      ProductLifecycleStatus lifecycleStatus,
      String brand,
      String gtin,
      String mpn,
      String currency,
      long eventVersion,
      UUID eventId,
      Instant processedAt) {

    this.id = Objects.requireNonNull(id, "id must not be null");
    this.categoryId = Objects.requireNonNull(categoryId, "categoryId must not be null");
    this.canonicalSlug = Objects.requireNonNull(canonicalSlug, "canonicalSlug must not be null");
    this.canonicalUrl = Objects.requireNonNull(canonicalUrl, "canonicalUrl must not be null");
    this.metaDescription =
        Objects.requireNonNull(metaDescription, "metaDescription must not be null");
    this.jsonLd = copyJson(jsonLd);
    this.lifecycleStatus =
        lifecycleStatus != null ? lifecycleStatus : ProductLifecycleStatus.fromInStock(inStock);
    this.inStock = this.lifecycleStatus.isInStock();
    this.brand = brand;
    this.gtin = gtin;
    this.mpn = mpn;
    this.currency =
        currency != null && !currency.isBlank()
            ? currency
            : LocaleSupport.defaultCurrency(id.locale());
    this.lastEventVersion = validateVersion(eventVersion);
    this.lastEventId = Objects.requireNonNull(eventId, "eventId must not be null");
    this.sitemapDirty = true;
    this.updatedAt = Objects.requireNonNull(processedAt, "processedAt must not be null");
  }

  public static SeoPage create(
      SeoPageId id,
      String categoryId,
      String canonicalSlug,
      String canonicalUrl,
      String metaDescription,
      JsonNode jsonLd,
      boolean inStock,
      long eventVersion,
      UUID eventId,
      Instant processedAt) {
    return create(
        id,
        categoryId,
        canonicalSlug,
        canonicalUrl,
        metaDescription,
        jsonLd,
        ProductLifecycleStatus.fromInStock(inStock),
        null,
        null,
        null,
        LocaleSupport.defaultCurrency(id.locale()),
        eventVersion,
        eventId,
        processedAt);
  }

  public static SeoPage create(
      SeoPageId id,
      String categoryId,
      String canonicalSlug,
      String canonicalUrl,
      String metaDescription,
      JsonNode jsonLd,
      ProductLifecycleStatus lifecycleStatus,
      String brand,
      String gtin,
      String mpn,
      String currency,
      long eventVersion,
      UUID eventId,
      Instant processedAt) {
    ProductLifecycleStatus effective =
        lifecycleStatus != null ? lifecycleStatus : ProductLifecycleStatus.IN_STOCK;
    return new SeoPage(
        id,
        categoryId,
        canonicalSlug,
        canonicalUrl,
        metaDescription,
        jsonLd,
        effective.isInStock(),
        effective,
        brand,
        gtin,
        mpn,
        currency,
        eventVersion,
        eventId,
        processedAt);
  }

  /**
   * Applies metadata only when the incoming event version is strictly newer.
   *
   * @return true if state changed, false if the event was duplicate or stale.
   */
  public boolean updateMetadata(
      String categoryId,
      String canonicalSlug,
      String canonicalUrl,
      String metaDescription,
      JsonNode jsonLd,
      boolean inStock,
      long eventVersion,
      UUID eventId,
      Instant processedAt) {
    return updateMetadata(
        categoryId,
        canonicalSlug,
        canonicalUrl,
        metaDescription,
        jsonLd,
        ProductLifecycleStatus.fromInStock(inStock),
        this.brand,
        this.gtin,
        this.mpn,
        this.currency,
        eventVersion,
        eventId,
        processedAt);
  }

  public boolean updateMetadata(
      String categoryId,
      String canonicalSlug,
      String canonicalUrl,
      String metaDescription,
      JsonNode jsonLd,
      ProductLifecycleStatus lifecycleStatus,
      String brand,
      String gtin,
      String mpn,
      String currency,
      long eventVersion,
      UUID eventId,
      Instant processedAt) {

    validateVersion(eventVersion);

    if (eventVersion <= this.lastEventVersion) {
      return false;
    }

    String nextCategoryId = Objects.requireNonNull(categoryId, "categoryId must not be null");
    String nextCanonicalSlug =
        Objects.requireNonNull(canonicalSlug, "canonicalSlug must not be null");
    String nextCanonicalUrl = Objects.requireNonNull(canonicalUrl, "canonicalUrl must not be null");
    String nextMetaDescription =
        Objects.requireNonNull(metaDescription, "metaDescription must not be null");
    JsonNode nextJsonLd = copyJson(jsonLd);
    ProductLifecycleStatus nextStatus =
        Objects.requireNonNull(lifecycleStatus, "lifecycleStatus must not be null");
    UUID nextEventId = Objects.requireNonNull(eventId, "eventId must not be null");
    Instant nextUpdatedAt = Objects.requireNonNull(processedAt, "processedAt must not be null");

    this.categoryId = nextCategoryId;
    this.canonicalSlug = nextCanonicalSlug;
    this.canonicalUrl = nextCanonicalUrl;
    this.metaDescription = nextMetaDescription;
    this.jsonLd = nextJsonLd;
    this.lifecycleStatus = nextStatus;
    this.inStock = nextStatus.isInStock();
    this.brand = brand;
    this.gtin = gtin;
    this.mpn = mpn;
    this.currency = currency != null && !currency.isBlank() ? currency : this.currency;
    this.lastEventVersion = eventVersion;
    this.lastEventId = nextEventId;
    this.sitemapDirty = true;
    this.updatedAt = nextUpdatedAt;

    return true;
  }

  public boolean markSitemapPublished(long publishedEventVersion) {
    if (!sitemapDirty || lastEventVersion != publishedEventVersion) {
      return false;
    }
    this.sitemapDirty = false;
    return true;
  }

  public JsonNode getJsonLd() {
    return jsonLd == null ? null : jsonLd.deepCopy();
  }

  private static JsonNode copyJson(JsonNode jsonLd) {
    return Objects.requireNonNull(jsonLd, "jsonLd must not be null").deepCopy();
  }

  private static long validateVersion(long version) {
    if (version <= 0) {
      throw new IllegalArgumentException("Event version must be positive");
    }
    return version;
  }

  @Override
  public boolean equals(Object other) {
    if (this == other) {
      return true;
    }
    if (!(other instanceof SeoPage that)) {
      return false;
    }
    return id != null && id.equals(that.getId());
  }

  @Override
  public int hashCode() {
    return id == null ? 0 : id.hashCode();
  }
}
