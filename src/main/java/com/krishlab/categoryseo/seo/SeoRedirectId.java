package com.krishlab.categoryseo.seo;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.io.Serializable;
import java.util.Objects;

@Embeddable
public record SeoRedirectId(
    @Column(name = "locale", length = 10, nullable = false) String locale,
    @Column(name = "old_slug", length = 255, nullable = false) String oldSlug)
    implements Serializable {

  public SeoRedirectId {
    Objects.requireNonNull(locale, "locale must not be null");
    Objects.requireNonNull(oldSlug, "oldSlug must not be null");
  }
}
