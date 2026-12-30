package com.krishlab.categoryseo.category;

import com.krishlab.categoryseo.seo.LocaleAlternateProjection;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CategorySeoPageRepository
    extends JpaRepository<CategorySeoPage, CategorySeoPageId> {

  boolean existsById_LocaleAndSitemapDirtyTrue(String locale);

  @Query(
      """
      SELECT new com.krishlab.categoryseo.category.CategorySitemapEntry(
          c.id.categoryId,
          c.canonicalUrl,
          c.updatedAt,
          c.lastEventVersion
      )
      FROM CategorySeoPage c
      WHERE c.id.locale = :locale
        AND c.active = true
        AND c.id.categoryId > :lastCategoryId
      ORDER BY c.id.categoryId ASC
      """)
  List<CategorySitemapEntry> findNextActiveBatch(
      @Param("locale") String locale, @Param("lastCategoryId") String lastCategoryId, Limit limit);

  @Query(
      """
      SELECT new com.krishlab.categoryseo.seo.LocaleAlternateProjection(
          c.id.categoryId,
          c.id.locale,
          c.canonicalUrl
      )
      FROM CategorySeoPage c
      WHERE c.id.categoryId = :categoryId
        AND c.active = true
      ORDER BY c.id.locale ASC
      """)
  List<LocaleAlternateProjection> findActiveAlternatesByCategoryId(
      @Param("categoryId") String categoryId);

  @Query(
      """
      SELECT new com.krishlab.categoryseo.seo.LocaleAlternateProjection(
          c.id.categoryId,
          c.id.locale,
          c.canonicalUrl
      )
      FROM CategorySeoPage c
      WHERE c.id.categoryId IN :categoryIds
        AND c.active = true
      ORDER BY c.id.categoryId ASC, c.id.locale ASC
      """)
  List<LocaleAlternateProjection> findActiveAlternatesByCategoryIds(
      @Param("categoryIds") Collection<String> categoryIds);

  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      value =
          """
          INSERT INTO category_seo_pages (
              locale, category_id, parent_category_id, title, h1, intro_description,
              canonical_slug, canonical_url, meta_description, json_ld, active,
              last_event_version, last_event_id, sitemap_dirty, version, updated_at
          )
          VALUES (
              :locale, :categoryId, :parentCategoryId, :title, :h1, :introDescription,
              :canonicalSlug, :canonicalUrl, :metaDescription, CAST(:jsonLd AS jsonb), :active,
              :eventVersion, :eventId, TRUE, 0, :updatedAt
          )
          ON CONFLICT (locale, category_id) DO UPDATE
          SET parent_category_id = EXCLUDED.parent_category_id,
              title              = EXCLUDED.title,
              h1                 = EXCLUDED.h1,
              intro_description  = EXCLUDED.intro_description,
              canonical_slug     = EXCLUDED.canonical_slug,
              canonical_url      = EXCLUDED.canonical_url,
              meta_description   = EXCLUDED.meta_description,
              json_ld            = EXCLUDED.json_ld,
              active             = EXCLUDED.active,
              last_event_version = EXCLUDED.last_event_version,
              last_event_id      = EXCLUDED.last_event_id,
              sitemap_dirty      = TRUE,
              version            = category_seo_pages.version + 1,
              updated_at         = EXCLUDED.updated_at
          WHERE category_seo_pages.last_event_version < EXCLUDED.last_event_version
          """,
      nativeQuery = true)
  int upsertIfNewer(
      @Param("locale") String locale,
      @Param("categoryId") String categoryId,
      @Param("parentCategoryId") String parentCategoryId,
      @Param("title") String title,
      @Param("h1") String h1,
      @Param("introDescription") String introDescription,
      @Param("canonicalSlug") String canonicalSlug,
      @Param("canonicalUrl") String canonicalUrl,
      @Param("metaDescription") String metaDescription,
      @Param("jsonLd") String jsonLd,
      @Param("active") boolean active,
      @Param("eventVersion") long eventVersion,
      @Param("eventId") UUID eventId,
      @Param("updatedAt") Instant updatedAt);

  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      """
      UPDATE CategorySeoPage c
      SET c.sitemapDirty = false,
          c.version = c.version + 1
      WHERE c.id = :id
        AND c.lastEventVersion = :publishedVersion
        AND c.sitemapDirty = true
      """)
  int markPublishedIfUnchanged(
      @Param("id") CategorySeoPageId id, @Param("publishedVersion") long publishedVersion);

  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      """
      UPDATE CategorySeoPage c
      SET c.sitemapDirty = false,
          c.version = c.version + 1
      WHERE c.id.locale = :locale
        AND c.active = false
        AND c.sitemapDirty = true
        AND c.updatedAt <= :exportStartedAt
      """)
  int markInactiveCleanBefore(
      @Param("locale") String locale, @Param("exportStartedAt") Instant exportStartedAt);
}
