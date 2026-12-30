package com.krishlab.categoryseo.category;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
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
    name = "category_seo_pages",
    uniqueConstraints = {
      @UniqueConstraint(
          name = "uq_category_seo_pages_locale_slug",
          columnNames = {"locale", "canonical_slug"})
    })
@Getter
public class CategorySeoPage {

  @EmbeddedId private CategorySeoPageId id;

  @Column(name = "parent_category_id", length = 64)
  private String parentCategoryId;

  @Column(name = "title", length = 255, nullable = false)
  private String title;

  @Column(name = "h1", length = 255, nullable = false)
  private String h1;

  @Column(name = "intro_description", length = 500, nullable = false)
  private String introDescription;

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

  @Column(name = "active", nullable = false)
  private boolean active = true;

  @Column(name = "last_event_version", nullable = false)
  private long lastEventVersion;

  @Column(name = "last_event_id", nullable = false)
  private UUID lastEventId;

  @Column(name = "sitemap_dirty", nullable = false)
  private boolean sitemapDirty = true;

  @Version
  @Column(name = "version", nullable = false)
  private Long version;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  protected CategorySeoPage() {}

  public static CategorySeoPage create(
      CategorySeoPageId id,
      String parentCategoryId,
      String title,
      String h1,
      String introDescription,
      String canonicalSlug,
      String canonicalUrl,
      String metaDescription,
      JsonNode jsonLd,
      boolean active,
      long eventVersion,
      UUID eventId,
      Instant updatedAt) {
    CategorySeoPage page = new CategorySeoPage();
    page.id = Objects.requireNonNull(id, "id must not be null");
    page.parentCategoryId = parentCategoryId;
    page.title = Objects.requireNonNull(title, "title must not be null");
    page.h1 = Objects.requireNonNull(h1, "h1 must not be null");
    page.introDescription =
        Objects.requireNonNull(introDescription, "introDescription must not be null");
    page.canonicalSlug = Objects.requireNonNull(canonicalSlug, "canonicalSlug must not be null");
    page.canonicalUrl = Objects.requireNonNull(canonicalUrl, "canonicalUrl must not be null");
    page.metaDescription =
        Objects.requireNonNull(metaDescription, "metaDescription must not be null");
    page.jsonLd = Objects.requireNonNull(jsonLd, "jsonLd must not be null").deepCopy();
    page.active = active;
    page.lastEventVersion = eventVersion;
    page.lastEventId = Objects.requireNonNull(eventId, "eventId must not be null");
    page.sitemapDirty = true;
    page.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt must not be null");
    return page;
  }

  public JsonNode getJsonLd() {
    return jsonLd == null ? null : jsonLd.deepCopy();
  }
}
