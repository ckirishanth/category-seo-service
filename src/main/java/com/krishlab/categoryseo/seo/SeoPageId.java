package com.krishlab.categoryseo.seo;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.io.Serializable;
import java.util.Objects;

@Embeddable
public record SeoPageId(
    @Column(name = "locale", length = 10, nullable = false) String locale,
    @Column(name = "product_id", length = 64, nullable = false) String productId)
    implements Serializable {

  public SeoPageId {
    Objects.requireNonNull(locale, "locale must not be null");
    Objects.requireNonNull(productId, "productId must not be null");
  }
}
