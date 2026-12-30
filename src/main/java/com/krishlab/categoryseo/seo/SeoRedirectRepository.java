package com.krishlab.categoryseo.seo;

import java.time.Instant;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SeoRedirectRepository extends JpaRepository<SeoRedirect, SeoRedirectId> {

  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      value =
          """
          INSERT INTO seo_redirects (locale, old_slug, new_slug, product_id, canonical_url, updated_at)
          VALUES (:locale, :oldSlug, :newSlug, :productId, :canonicalUrl, :updatedAt)
          ON CONFLICT (locale, old_slug) DO UPDATE
          SET new_slug      = EXCLUDED.new_slug,
              product_id    = EXCLUDED.product_id,
              canonical_url = EXCLUDED.canonical_url,
              updated_at    = EXCLUDED.updated_at
          WHERE seo_redirects.updated_at <= EXCLUDED.updated_at
          """,
      nativeQuery = true)
  int upsertRedirect(
      @Param("locale") String locale,
      @Param("oldSlug") String oldSlug,
      @Param("newSlug") String newSlug,
      @Param("productId") String productId,
      @Param("canonicalUrl") String canonicalUrl,
      @Param("updatedAt") Instant updatedAt);

  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      """
      UPDATE SeoRedirect r
      SET r.newSlug = :newSlug,
          r.canonicalUrl = :canonicalUrl,
          r.updatedAt = :updatedAt
      WHERE r.id.locale = :locale
        AND r.productId = :productId
        AND r.id.oldSlug <> :newSlug
        AND (r.newSlug <> :newSlug OR r.canonicalUrl <> :canonicalUrl)
      """)
  int flattenRedirectsForProduct(
      @Param("locale") String locale,
      @Param("productId") String productId,
      @Param("newSlug") String newSlug,
      @Param("canonicalUrl") String canonicalUrl,
      @Param("updatedAt") Instant updatedAt);

  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(
      """
      DELETE FROM SeoRedirect r
      WHERE r.id.locale = :locale
        AND r.productId = :productId
        AND r.id.oldSlug = :newSlug
      """)
  void deleteSelfRedirect(
      @Param("locale") String locale,
      @Param("productId") String productId,
      @Param("newSlug") String newSlug);
}
