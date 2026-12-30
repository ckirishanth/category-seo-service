package com.krishlab.categoryseo.seo;

import lombok.Getter;

/** Thrown when an SEO page for the requested locale and product ID does not exist. */
@Getter
public class SeoPageNotFoundException extends RuntimeException {

  private final String locale;
  private final String productId;

  public SeoPageNotFoundException(String locale, String productId) {
    super("SEO page not found for locale='%s', productId='%s'".formatted(locale, productId));
    this.locale = locale;
    this.productId = productId;
  }
}
