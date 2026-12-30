package com.krishlab.categoryseo.seo;

import lombok.Getter;

/** Thrown when no redirect rule exists for a given locale and slug. */
@Getter
public class SeoRedirectNotFoundException extends RuntimeException {

  private final String locale;
  private final String slug;

  public SeoRedirectNotFoundException(String locale, String slug) {
    super("No redirect found for locale='%s', slug='%s'".formatted(locale, slug));
    this.locale = locale;
    this.slug = slug;
  }
}
