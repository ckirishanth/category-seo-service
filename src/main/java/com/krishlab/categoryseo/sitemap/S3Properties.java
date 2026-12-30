package com.krishlab.categoryseo.sitemap;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** Configuration properties for S3 sitemap storage under {@code seo.s3}. */
@Validated
@ConfigurationProperties(prefix = "seo.s3")
public record S3Properties(
    String endpoint,
    @NotBlank String region,
    @NotBlank String sitemapBucket,
    boolean pathStyleAccess) {
  public S3Properties {
    if (region == null || region.isBlank()) {
      region = "eu-central-1";
    }
  }
}
