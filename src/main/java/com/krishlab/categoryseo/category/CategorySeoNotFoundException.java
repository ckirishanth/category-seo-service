package com.krishlab.categoryseo.category;

import lombok.Getter;

@Getter
public class CategorySeoNotFoundException extends RuntimeException {

  private final String locale;
  private final String categoryId;

  public CategorySeoNotFoundException(String locale, String categoryId) {
    super(
        "Category SEO page not found for locale='%s', categoryId='%s'"
            .formatted(locale, categoryId));
    this.locale = locale;
    this.categoryId = categoryId;
  }
}
