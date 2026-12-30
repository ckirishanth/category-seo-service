package com.krishlab.categoryseo.seo;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import lombok.Getter;

/**
 * Tracks flattened 301 redirect mappings from superseded product slugs to current canonical slugs.
 */
@Entity
@Table(name = "seo_redirects")
@Getter
public class SeoRedirect {

  @EmbeddedId private SeoRedirectId id;

  @Column(name = "new_slug", length = 255, nullable = false)
  private String newSlug;

  @Column(name = "product_id", length = 64, nullable = false)
  private String productId;

  @Column(name = "canonical_url", length = 512, nullable = false)
  private String canonicalUrl;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  protected SeoRedirect() {}

  public SeoRedirect(
      SeoRedirectId id, String newSlug, String productId, String canonicalUrl, Instant updatedAt) {
    this.id = Objects.requireNonNull(id, "id must not be null");
    this.newSlug = Objects.requireNonNull(newSlug, "newSlug must not be null");
    this.productId = Objects.requireNonNull(productId, "productId must not be null");
    this.canonicalUrl = Objects.requireNonNull(canonicalUrl, "canonicalUrl must not be null");
    this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt must not be null");
  }
}
