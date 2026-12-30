package com.krishlab.categoryseo.seo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class LocaleSupportTest {

  @Test
  void mapsAllSupportedLocalesToBcp47HreflangTags() {
    assertThat(LocaleSupport.toHreflang("de_DE")).isEqualTo("de-DE");
    assertThat(LocaleSupport.toHreflang("at_AT")).isEqualTo("de-AT");
    assertThat(LocaleSupport.toHreflang("ch_DE")).isEqualTo("de-CH");
    assertThat(LocaleSupport.toHreflang("fr_FR")).isEqualTo("fr-FR");
    assertThat(LocaleSupport.toHreflang("nl_NL")).isEqualTo("nl-NL");
  }

  @Test
  void mapsAllSupportedLocalesToMarketPrefixesAndCurrencies() {
    assertThat(LocaleSupport.toMarketPrefix("de_DE")).isEqualTo("de");
    assertThat(LocaleSupport.toMarketPrefix("at_AT")).isEqualTo("at");
    assertThat(LocaleSupport.toMarketPrefix("ch_DE")).isEqualTo("ch");
    assertThat(LocaleSupport.toMarketPrefix("fr_FR")).isEqualTo("fr");
    assertThat(LocaleSupport.toMarketPrefix("nl_NL")).isEqualTo("nl");

    assertThat(LocaleSupport.defaultCurrency("de_DE")).isEqualTo("EUR");
    assertThat(LocaleSupport.defaultCurrency("ch_DE")).isEqualTo("CHF");
    assertThat(LocaleSupport.isSupported("de_DE")).isTrue();
    assertThat(LocaleSupport.isSupported("xx_XX")).isFalse();
    assertThat(LocaleSupport.isSupported(null)).isFalse();
  }

  @Test
  void rejectsUnsupportedLocales() {
    assertThatThrownBy(() -> LocaleSupport.toHreflang("es_ES"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("Unsupported locale=es_ES");
    assertThatThrownBy(() -> LocaleSupport.toMarketPrefix(null))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> LocaleSupport.defaultCurrency("xx_XX"))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
