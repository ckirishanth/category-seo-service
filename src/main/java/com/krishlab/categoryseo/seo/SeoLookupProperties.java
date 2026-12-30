package com.krishlab.categoryseo.seo;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** HTTP caching and ETag configuration for storefront SEO lookups under {@code seo.lookup}. */
@Validated
@ConfigurationProperties(prefix = "seo.lookup")
public record SeoLookupProperties(
    @NotBlank String etagVersion,
    @NotNull Duration cacheMaxAge,
    @NotNull Duration staleWhileRevalidate) {
  public SeoLookupProperties {
    if (etagVersion == null || etagVersion.isBlank()) {
      etagVersion = "1";
    }
    if (cacheMaxAge == null) {
      cacheMaxAge = Duration.ofSeconds(60);
    }
    if (staleWhileRevalidate == null) {
      staleWhileRevalidate = Duration.ofSeconds(300);
    }
  }
}
