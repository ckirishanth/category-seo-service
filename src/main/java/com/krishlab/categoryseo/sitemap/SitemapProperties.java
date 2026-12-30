package com.krishlab.categoryseo.sitemap;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.validation.annotation.Validated;

/** Configuration properties for sitemap generation and scheduling under {@code seo.sitemap}. */
@Validated
@ConfigurationProperties(prefix = "seo.sitemap")
public record SitemapProperties(
    @Min(1) Integer maxUrlsPerShard,
    @Min(128) Integer maxBytesPerShard,
    boolean includeOutOfStock,
    @NotBlank String cron,
    boolean schedulingEnabled,
    String publicBaseUrl) {
  public static final int DEFAULT_MAX_URLS_PER_SHARD = 50_000;
  public static final int DEFAULT_MAX_BYTES_PER_SHARD =
      50 * 1024 * 1024; // 50 MB uncompressed limit

  @ConstructorBinding
  public SitemapProperties {
    if (maxUrlsPerShard == null) {
      maxUrlsPerShard = DEFAULT_MAX_URLS_PER_SHARD;
    }
    if (maxBytesPerShard == null) {
      maxBytesPerShard = DEFAULT_MAX_BYTES_PER_SHARD;
    }
    if (cron == null || cron.isBlank()) {
      cron = "0 */15 * * * *";
    }
  }

  public SitemapProperties(Integer maxUrlsPerShard, String cron, boolean schedulingEnabled) {
    this(maxUrlsPerShard, DEFAULT_MAX_BYTES_PER_SHARD, false, cron, schedulingEnabled, null);
  }
}
