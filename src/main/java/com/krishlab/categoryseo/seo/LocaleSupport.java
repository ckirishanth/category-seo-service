package com.krishlab.categoryseo.seo;

import java.util.Map;
import java.util.Set;

/**
 * Canonical mapping of supported storefront locales to market URL prefixes, BCP 47 {@code hreflang}
 * tags, and default ISO 4217 currencies.
 */
public final class LocaleSupport {

  public static final Set<String> SUPPORTED_LOCALES =
      Set.of("de_DE", "at_AT", "ch_DE", "fr_FR", "nl_NL");

  private static final Map<String, String> MARKET_PREFIXES =
      Map.of(
          "de_DE", "de",
          "at_AT", "at",
          "ch_DE", "ch",
          "fr_FR", "fr",
          "nl_NL", "nl");

  private static final Map<String, String> HREFLANG_TAGS =
      Map.of(
          "de_DE", "de-DE",
          "at_AT", "de-AT",
          "ch_DE", "de-CH",
          "fr_FR", "fr-FR",
          "nl_NL", "nl-NL");

  private static final Map<String, String> DEFAULT_CURRENCIES =
      Map.of(
          "de_DE", "EUR",
          "at_AT", "EUR",
          "ch_DE", "CHF",
          "fr_FR", "EUR",
          "nl_NL", "EUR");

  private LocaleSupport() {}

  public static boolean isSupported(String locale) {
    return locale != null && SUPPORTED_LOCALES.contains(locale);
  }

  public static String toMarketPrefix(String locale) {
    String prefix = locale != null ? MARKET_PREFIXES.get(locale) : null;
    if (prefix == null) {
      throw new IllegalArgumentException("Unsupported locale=" + locale);
    }
    return prefix;
  }

  public static String toHreflang(String locale) {
    String tag = locale != null ? HREFLANG_TAGS.get(locale) : null;
    if (tag == null) {
      throw new IllegalArgumentException("Unsupported locale=" + locale);
    }
    return tag;
  }

  public static String defaultCurrency(String locale) {
    String currency = locale != null ? DEFAULT_CURRENCIES.get(locale) : null;
    if (currency == null) {
      throw new IllegalArgumentException("Unsupported locale=" + locale);
    }
    return currency;
  }
}
