package com.krishlab.categoryseo.seo;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SeoPageRepository extends JpaRepository<SeoPage, SeoPageId> {

  /**
   * Locks an existing SEO row for the duration of the surrounding transaction so concurrent
   * retry/main-topic deliveries for the same SKU cannot miss a slug redirect transition.
   */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("SELECT p FROM SeoPage p WHERE p.id = :id")
  Optional<SeoPage> findByIdForUpdate(@Param("id") SeoPageId id);

  /**
   * Uses partial index idx_seo_pages_dirty (locale, updated_at) WHERE sitemap_dirty = TRUE to
   * short-circuit idle locales without scanning active products.
   */
  boolean existsById_LocaleAndSitemapDirtyTrue(String locale);

  /** Projects only the fields needed for XML sitemap generation for indexable products. */
  @Query(
      """
      SELECT new com.krishlab.categoryseo.seo.SitemapEntry(
          p.id.productId,
          p.canonicalUrl,
          p.updatedAt,
          p.lastEventVersion
      )
      FROM SeoPage p
      WHERE p.id.locale = :locale
        AND p.lifecycleStatus <> com.krishlab.categoryseo.seo.ProductLifecycleStatus.DISCONTINUED
        AND (:includeOutOfStock = true
             OR p.lifecycleStatus = com.krishlab.categoryseo.seo.ProductLifecycleStatus.IN_STOCK)
        AND p.id.productId > :lastProductId
      ORDER BY p.id.productId ASC
      """)
  List<SitemapEntry> findNextSitemapBatch(
      @Param("locale") String locale,
      @Param("lastProductId") String lastProductId,
      @Param("includeOutOfStock") boolean includeOutOfStock,
      Limit limit);

  /** Convenience query exporting only IN_STOCK products. */
  default List<SitemapEntry> findNextActiveBatch(String locale, String lastProductId, Limit limit) {
    return findNextSitemapBatch(locale, lastProductId, false, limit);
  }

  /**
   * Returns all indexable localized URLs for a single product (excluding DISCONTINUED and
   * respecting the configured OUT_OF_STOCK policy).
   */
  @Query(
      """
      SELECT new com.krishlab.categoryseo.seo.LocaleAlternateProjection(
          p.id.productId,
          p.id.locale,
          p.canonicalUrl
      )
      FROM SeoPage p
      WHERE p.id.productId = :productId
        AND p.lifecycleStatus <> com.krishlab.categoryseo.seo.ProductLifecycleStatus.DISCONTINUED
        AND (:includeOutOfStock = true
             OR p.lifecycleStatus = com.krishlab.categoryseo.seo.ProductLifecycleStatus.IN_STOCK)
      ORDER BY p.id.locale ASC
      """)
  List<LocaleAlternateProjection> findIndexableAlternatesByProductId(
      @Param("productId") String productId, @Param("includeOutOfStock") boolean includeOutOfStock);

  /**
   * Bulk lookup of indexable cross-locale alternates for sitemap shard export (avoids N+1 queries).
   */
  @Query(
      """
      SELECT new com.krishlab.categoryseo.seo.LocaleAlternateProjection(
          p.id.productId,
          p.id.locale,
          p.canonicalUrl
      )
      FROM SeoPage p
      WHERE p.id.productId IN :productIds
        AND p.lifecycleStatus <> com.krishlab.categoryseo.seo.ProductLifecycleStatus.DISCONTINUED
        AND (:includeOutOfStock = true
             OR p.lifecycleStatus = com.krishlab.categoryseo.seo.ProductLifecycleStatus.IN_STOCK)
      ORDER BY p.id.productId ASC, p.id.locale ASC
      """)
  List<LocaleAlternateProjection> findIndexableAlternatesByProductIds(
      @Param("productIds") Collection<String> productIds,
      @Param("includeOutOfStock") boolean includeOutOfStock);

  /**
   * Atomic PostgreSQL conditional UPSERT: resolves concurrent first-inserts and enforces monotonic
   * event ordering in a single database round-trip.
   *
   * @return 1 if inserted or updated, 0 if incoming eventVersion was duplicate or stale.
   */
  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      value =
          """
          INSERT INTO seo_pages (
              locale, product_id, category_id, canonical_slug, canonical_url,
              meta_description, json_ld, in_stock, lifecycle_status,
              brand, gtin, mpn, currency,
              last_event_version, last_event_id, sitemap_dirty, version, updated_at
          )
          VALUES (
              :locale, :productId, :categoryId, :canonicalSlug, :canonicalUrl,
              :metaDescription, CAST(:jsonLd AS jsonb), :inStock, :lifecycleStatus,
              :brand, :gtin, :mpn, :currency,
              :eventVersion, :eventId, TRUE, 0, :updatedAt
          )
          ON CONFLICT (locale, product_id) DO UPDATE
          SET category_id        = EXCLUDED.category_id,
              canonical_slug     = EXCLUDED.canonical_slug,
              canonical_url      = EXCLUDED.canonical_url,
              meta_description   = EXCLUDED.meta_description,
              json_ld            = EXCLUDED.json_ld,
              in_stock           = EXCLUDED.in_stock,
              lifecycle_status   = EXCLUDED.lifecycle_status,
              brand              = EXCLUDED.brand,
              gtin               = EXCLUDED.gtin,
              mpn                = EXCLUDED.mpn,
              currency           = EXCLUDED.currency,
              last_event_version = EXCLUDED.last_event_version,
              last_event_id      = EXCLUDED.last_event_id,
              sitemap_dirty      = TRUE,
              version            = seo_pages.version + 1,
              updated_at         = EXCLUDED.updated_at
          WHERE seo_pages.last_event_version < EXCLUDED.last_event_version
          """,
      nativeQuery = true)
  int upsertIfNewer(
      @Param("locale") String locale,
      @Param("productId") String productId,
      @Param("categoryId") String categoryId,
      @Param("canonicalSlug") String canonicalSlug,
      @Param("canonicalUrl") String canonicalUrl,
      @Param("metaDescription") String metaDescription,
      @Param("jsonLd") String jsonLd,
      @Param("inStock") boolean inStock,
      @Param("lifecycleStatus") String lifecycleStatus,
      @Param("brand") String brand,
      @Param("gtin") String gtin,
      @Param("mpn") String mpn,
      @Param("currency") String currency,
      @Param("eventVersion") long eventVersion,
      @Param("eventId") UUID eventId,
      @Param("updatedAt") Instant updatedAt);

  /** Backward-compatible overload defaulting lifecycle status from {@code inStock}. */
  default int upsertIfNewer(
      String locale,
      String productId,
      String categoryId,
      String canonicalSlug,
      String canonicalUrl,
      String metaDescription,
      String jsonLd,
      boolean inStock,
      long eventVersion,
      UUID eventId,
      Instant updatedAt) {
    return upsertIfNewer(
        locale,
        productId,
        categoryId,
        canonicalSlug,
        canonicalUrl,
        metaDescription,
        jsonLd,
        inStock,
        ProductLifecycleStatus.fromInStock(inStock).name(),
        null,
        null,
        null,
        LocaleSupport.defaultCurrency(locale),
        eventVersion,
        eventId,
        updatedAt);
  }

  /**
   * Version-aware dirty reset: clears sitemap_dirty only if last_event_version still matches the
   * version exported to S3, incrementing optimistic lock version.
   */
  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      """
      UPDATE SeoPage p
      SET p.sitemapDirty = false,
          p.version = p.version + 1
      WHERE p.id = :id
        AND p.lastEventVersion = :publishedVersion
        AND p.sitemapDirty = true
      """)
  int markPublishedIfUnchanged(
      @Param("id") SeoPageId id, @Param("publishedVersion") long publishedVersion);

  /**
   * Clears sitemap_dirty for rows omitted from shards (DISCONTINUED always, and OUT_OF_STOCK when
   * {@code includeOutOfStock} is false), provided they were not updated after export started.
   */
  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      """
      UPDATE SeoPage p
      SET p.sitemapDirty = false,
          p.version = p.version + 1
      WHERE p.id.locale = :locale
        AND p.sitemapDirty = true
        AND p.updatedAt <= :exportStartedAt
        AND (p.lifecycleStatus = com.krishlab.categoryseo.seo.ProductLifecycleStatus.DISCONTINUED
             OR (:includeOutOfStock = false
                 AND p.lifecycleStatus = com.krishlab.categoryseo.seo.ProductLifecycleStatus.OUT_OF_STOCK))
      """)
  int markExcludedCleanBefore(
      @Param("locale") String locale,
      @Param("exportStartedAt") Instant exportStartedAt,
      @Param("includeOutOfStock") boolean includeOutOfStock);

  default int markOutOfStockCleanBefore(String locale, Instant exportStartedAt) {
    return markExcludedCleanBefore(locale, exportStartedAt, false);
  }
}
