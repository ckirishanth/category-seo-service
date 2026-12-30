package com.krishlab.categoryseo.category;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.io.Serializable;
import java.util.Objects;

@Embeddable
public record CategorySeoPageId(
    @Column(name = "locale", length = 10, nullable = false) String locale,
    @Column(name = "category_id", length = 64, nullable = false) String categoryId)
    implements Serializable {

  public CategorySeoPageId {
    Objects.requireNonNull(locale, "locale must not be null");
    Objects.requireNonNull(categoryId, "categoryId must not be null");
  }
}
