package com.krishlab.categoryseo.seo;

import lombok.Getter;

/**
 * Thrown when a requested product SEO page has been permanently discontinued ({@code 410 Gone}).
 */
@Getter
public class ProductGoneException extends RuntimeException {

  private final String locale;
  private final String productId;

  public ProductGoneException(String locale, String productId) {
    super(
        "Product has been permanently discontinued for locale='%s', productId='%s'"
            .formatted(locale, productId));
    this.locale = locale;
    this.productId = productId;
  }
}
