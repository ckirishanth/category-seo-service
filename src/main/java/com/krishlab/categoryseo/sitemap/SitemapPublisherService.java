package com.krishlab.categoryseo.sitemap;

import com.krishlab.categoryseo.category.CategorySeoPageId;
import com.krishlab.categoryseo.category.CategorySeoPageRepository;
import com.krishlab.categoryseo.category.CategorySitemapEntry;
import com.krishlab.categoryseo.config.SeoMetrics;
import com.krishlab.categoryseo.seo.HreflangAlternate;
import com.krishlab.categoryseo.seo.LocaleAlternateProjection;
import com.krishlab.categoryseo.seo.LocaleSupport;
import com.krishlab.categoryseo.seo.ProductEventValidator;
import com.krishlab.categoryseo.seo.SeoPageId;
import com.krishlab.categoryseo.seo.SeoPageRepository;
import com.krishlab.categoryseo.seo.SitemapEntry;
import io.micrometer.core.instrument.Timer;
import io.swagger.v3.oas.annotations.media.Schema;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.sql.Array;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPOutputStream;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.data.domain.Limit;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

@Slf4j
@Service
@RequiredArgsConstructor
@EnableConfigurationProperties(SitemapProperties.class)
public class SitemapPublisherService {

  private static final int DB_FETCH_SIZE = 1000;
  private static final int DIRTY_RESET_BATCH_SIZE = 500;
  private static final DateTimeFormatter RUN_TIMESTAMP_FORMAT =
      DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);

  static final String URLSET_HEADER =
      """
      <?xml version="1.0" encoding="UTF-8"?>
      <urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9" xmlns:xhtml="http://www.w3.org/1999/xhtml">
      """;
  static final String URLSET_FOOTER = "</urlset>\n";
  private static final int HEADER_FOOTER_BYTES =
      (URLSET_HEADER + URLSET_FOOTER).getBytes(StandardCharsets.UTF_8).length;

  static final String MARK_PRODUCTS_CLEAN_BATCH_SQL =
      """
      UPDATE seo_pages p
      SET sitemap_dirty = false,
          version = p.version + 1
      FROM unnest(?, ?) AS b(product_id, event_version)
      WHERE p.locale = ?
        AND p.product_id = b.product_id
        AND p.last_event_version = b.event_version
        AND p.sitemap_dirty = true
      """;

  static final String MARK_CATEGORIES_CLEAN_BATCH_SQL =
      """
      UPDATE category_seo_pages c
      SET sitemap_dirty = false,
          version = c.version + 1
      FROM unnest(?, ?) AS b(category_id, event_version)
      WHERE c.locale = ?
        AND c.category_id = b.category_id
        AND c.last_event_version = b.event_version
        AND c.sitemap_dirty = true
      """;

  private final SeoPageRepository repository;
  private final CategorySeoPageRepository categoryRepository;
  private final S3Client s3Client;
  private final S3Properties s3Properties;
  private final SitemapProperties sitemapProperties;
  private final SitemapPublishLock publishLock;
  private final TransactionTemplate transactionTemplate;
  private final JdbcTemplate jdbcTemplate;
  private final SeoMetrics seoMetrics;

  @Value("${seo.base-url}")
  private String baseUrl;

  @Schema(description = "Summary of a sitemap publish attempt for a single locale")
  public record PublishSummary(
      @Schema(description = "Market locale code", example = "de_DE") String locale,
      @Schema(
              description = "Total gzipped XML shards uploaded (products + categories)",
              example = "2")
          int shardsPublished,
      @Schema(description = "Total active URLs exported (products + categories)", example = "3")
          int urlsPublished,
      @Schema(description = "Rows whose sitemap_dirty flag was cleared", example = "4")
          int rowsMarkedClean,
      @Schema(
              description = "S3 object key for the sitemap index",
              example = "sitemaps/de_DE/sitemap-index.xml")
          String indexKey,
      @Schema(
              description = "Run-scoped S3 prefix holding this publish's shards",
              example = "sitemaps/de_DE/runs/20261219T140000Z")
          String runPrefix,
      @Schema(description = "Number of product shards uploaded", example = "1")
          int productShardsPublished,
      @Schema(description = "Number of category shards uploaded", example = "1")
          int categoryShardsPublished,
      @Schema(description = "Total product URLs exported", example = "2") int productUrlsPublished,
      @Schema(description = "Total category URLs exported", example = "1")
          int categoryUrlsPublished,
      @Schema(description = "True when skipped because no dirty rows existed", example = "false")
          boolean skippedNoChanges,
      @Schema(
              description = "True when skipped because another publish held the advisory lock",
              example = "false")
          boolean skippedLocked) {}

  /**
   * Renderable sitemap URL entry carrying its actual content modification timestamp and alternates.
   */
  public record SitemapUrlItem(
      String canonicalUrl, Instant updatedAt, List<HreflangAlternate> alternates) {

    public SitemapUrlItem {
      alternates = alternates == null ? List.of() : List.copyOf(alternates);
    }
  }

  record UploadedShard(String key, Instant lastModified) {}

  /** Publishes sitemaps for all supported locales that have dirty product or category records. */
  public void publishAllDirtyLocales() {
    for (String locale : ProductEventValidator.SUPPORTED_LOCALES) {
      try {
        publishForLocale(locale, false);
      } catch (Exception ex) {
        log.error("Scheduled sitemap publish failed for locale={}", locale, ex);
      }
    }
  }

  /**
   * Generates and uploads versioned product &amp; category shards without holding a DB transaction
   * open during S3 I/O. Guarded per locale by a PostgreSQL session-level advisory lock.
   */
  public PublishSummary publishForLocale(String locale, boolean force) {
    if (locale == null || !ProductEventValidator.SUPPORTED_LOCALES.contains(locale)) {
      throw new IllegalArgumentException("Unsupported locale=" + locale);
    }
    return publishLock
        .tryWithLock(locale, () -> doPublishForLocale(locale, force))
        .orElseGet(() -> {
          seoMetrics.recordSitemapPublishRun(locale, "skipped_locked");
          return new PublishSummary(locale, 0, 0, 0, null, null, 0, 0, 0, 0, false, true);
        });
  }

  private PublishSummary doPublishForLocale(String locale, boolean force) {
    int maxUrlsPerShard = sitemapProperties.maxUrlsPerShard();
    int maxBytesPerShard = sitemapProperties.maxBytesPerShard();
    boolean includeOutOfStock = sitemapProperties.includeOutOfStock();
    Timer.Sample sample = seoMetrics.startTimer();

    String outcome = "failed";
    try {
      boolean hasDirtyProducts = repository.existsById_LocaleAndSitemapDirtyTrue(locale);
      boolean hasDirtyCategories = categoryRepository.existsById_LocaleAndSitemapDirtyTrue(locale);
      if (!force && !hasDirtyProducts && !hasDirtyCategories) {
        outcome = "skipped_no_changes";
        log.info("Skipping sitemap generation for idle locale={}", locale);
        return new PublishSummary(locale, 0, 0, 0, null, null, 0, 0, 0, 0, true, false);
      }

      Instant exportStartedAt = Instant.now();
      String runTimestamp = RUN_TIMESTAMP_FORMAT.format(exportStartedAt);
      String runPrefix = "sitemaps/%s/runs/%s".formatted(locale, runTimestamp);

      List<UploadedShard> uploadedShards = new ArrayList<>();

      // Phase 1 & 2a: Export product shards under run-scoped prefix
      List<PublishedProductEntry> exportedProducts = new ArrayList<>();
      int productShards =
          exportProductShards(
              locale,
              runPrefix,
              maxUrlsPerShard,
              maxBytesPerShard,
              includeOutOfStock,
              uploadedShards,
              exportedProducts);

      // Phase 1 & 2b: Export category shards under the same run-scoped prefix
      List<PublishedCategoryEntry> exportedCategories = new ArrayList<>();
      int categoryShards =
          exportCategoryShards(
              locale,
              runPrefix,
              maxUrlsPerShard,
              maxBytesPerShard,
              uploadedShards,
              exportedCategories);

      // Overwrite sitemap-index.xml ONLY after every shard object is durably stored in S3
      String indexKey = "sitemaps/%s/sitemap-index.xml".formatted(locale);
      uploadIndex(locale, indexKey, uploadedShards);

      // Phase 3: Clear sitemap_dirty in small transactions only where version is unchanged
      int cleanedRows = clearProductDirtyFlagsInChunks(exportedProducts);
      Integer excludedProductsCleaned =
          transactionTemplate.execute(
              _ -> repository.markExcludedCleanBefore(locale, exportStartedAt, includeOutOfStock));
      if (excludedProductsCleaned != null) {
        cleanedRows += excludedProductsCleaned;
      }

      cleanedRows += clearCategoryDirtyFlagsInChunks(exportedCategories);
      Integer inactiveCategoriesCleaned =
          transactionTemplate.execute(
              _ -> categoryRepository.markInactiveCleanBefore(locale, exportStartedAt));
      if (inactiveCategoriesCleaned != null) {
        cleanedRows += inactiveCategoriesCleaned;
      }

      int productUrls = exportedProducts.size();
      int categoryUrls = exportedCategories.size();
      int totalUrls = productUrls + categoryUrls;
      int totalShards = productShards + categoryShards;

      seoMetrics.recordSitemapUrlsPublished(locale, totalUrls);
      outcome = "published";
      log.info(
          "Published sitemap locale={} runPrefix={} productShards={} categoryShards={} urls={} cleanedRows={}",
          locale,
          runPrefix,
          productShards,
          categoryShards,
          totalUrls,
          cleanedRows);

      return new PublishSummary(
          locale,
          totalShards,
          totalUrls,
          cleanedRows,
          indexKey,
          runPrefix,
          productShards,
          categoryShards,
          productUrls,
          categoryUrls,
          false,
          false);
    } finally {
      seoMetrics.recordSitemapPublishRun(locale, outcome);
      seoMetrics.stopSitemapPublishDuration(sample, locale);
    }
  }

  private int exportProductShards(
      String locale,
      String runPrefix,
      int maxUrlsPerShard,
      int maxBytesPerShard,
      boolean includeOutOfStock,
      List<UploadedShard> uploadedShards,
      List<PublishedProductEntry> exportedEntries) {
    String cursor = "";
    int shardNumber = 1;
    int shardsUploaded = 0;

    ShardBuilder builder = new ShardBuilder(maxUrlsPerShard, maxBytesPerShard);

    while (true) {
      List<SitemapEntry> batch =
          repository.findNextSitemapBatch(
              locale, cursor, includeOutOfStock, Limit.of(DB_FETCH_SIZE));
      if (batch.isEmpty()) {
        break;
      }

      List<String> productIds = batch.stream().map(SitemapEntry::productId).toList();
      Map<String, List<HreflangAlternate>> alternatesByProduct =
          groupAlternates(
              repository.findIndexableAlternatesByProductIds(productIds, includeOutOfStock));

      for (SitemapEntry entry : batch) {
        List<HreflangAlternate> alternates =
            alternatesByProduct.getOrDefault(entry.productId(), List.of());
        SitemapUrlItem item =
            new SitemapUrlItem(entry.canonicalUrl(), entry.updatedAt(), alternates);
        String rendered = renderUrlElement(item);
        int elementBytes = rendered.getBytes(StandardCharsets.UTF_8).length;

        if (!builder.canFit(elementBytes)) {
          uploadedShards.add(uploadShard(locale, runPrefix, "products", shardNumber++, builder));
          shardsUploaded++;
          builder.reset();
        }

        builder.add(rendered, elementBytes, item.updatedAt());
        exportedEntries.add(
            new PublishedProductEntry(
                new SeoPageId(locale, entry.productId()), entry.lastEventVersion()));
      }

      cursor = batch.getLast().productId();
    }

    if (!builder.isEmpty()) {
      uploadedShards.add(uploadShard(locale, runPrefix, "products", shardNumber, builder));
      shardsUploaded++;
    }

    return shardsUploaded;
  }

  private int exportCategoryShards(
      String locale,
      String runPrefix,
      int maxUrlsPerShard,
      int maxBytesPerShard,
      List<UploadedShard> uploadedShards,
      List<PublishedCategoryEntry> exportedEntries) {
    String cursor = "";
    int shardNumber = 1;
    int shardsUploaded = 0;

    ShardBuilder builder = new ShardBuilder(maxUrlsPerShard, maxBytesPerShard);

    while (true) {
      List<CategorySitemapEntry> batch =
          categoryRepository.findNextActiveBatch(locale, cursor, Limit.of(DB_FETCH_SIZE));
      if (batch.isEmpty()) {
        break;
      }

      List<String> categoryIds = batch.stream().map(CategorySitemapEntry::categoryId).toList();
      Map<String, List<HreflangAlternate>> alternatesByCategory =
          groupAlternates(categoryRepository.findActiveAlternatesByCategoryIds(categoryIds));

      for (CategorySitemapEntry entry : batch) {
        List<HreflangAlternate> alternates =
            alternatesByCategory.getOrDefault(entry.categoryId(), List.of());
        SitemapUrlItem item =
            new SitemapUrlItem(entry.canonicalUrl(), entry.updatedAt(), alternates);
        String rendered = renderUrlElement(item);
        int elementBytes = rendered.getBytes(StandardCharsets.UTF_8).length;

        if (!builder.canFit(elementBytes)) {
          uploadedShards.add(uploadShard(locale, runPrefix, "categories", shardNumber++, builder));
          shardsUploaded++;
          builder.reset();
        }

        builder.add(rendered, elementBytes, item.updatedAt());
        exportedEntries.add(
            new PublishedCategoryEntry(
                new CategorySeoPageId(locale, entry.categoryId()), entry.lastEventVersion()));
      }

      cursor = batch.getLast().categoryId();
    }

    if (!builder.isEmpty()) {
      uploadedShards.add(uploadShard(locale, runPrefix, "categories", shardNumber, builder));
      shardsUploaded++;
    }

    return shardsUploaded;
  }

  private int clearProductDirtyFlagsInChunks(List<PublishedProductEntry> entries) {
    int totalCleaned = 0;
    for (int start = 0; start < entries.size(); start += DIRTY_RESET_BATCH_SIZE) {
      int end = Math.min(start + DIRTY_RESET_BATCH_SIZE, entries.size());
      List<PublishedProductEntry> chunk = entries.subList(start, end);
      String locale = chunk.getFirst().id().locale();
      String[] ids = chunk.stream().map(e -> e.id().productId()).toArray(String[]::new);
      Long[] versions = chunk.stream().map(PublishedProductEntry::version).toArray(Long[]::new);

      Integer chunkCleaned =
          transactionTemplate.execute(
              _ -> executeBatchDirtyReset(MARK_PRODUCTS_CLEAN_BATCH_SQL, locale, ids, versions));

      if (chunkCleaned != null) {
        totalCleaned += chunkCleaned;
      }
    }
    return totalCleaned;
  }

  private int clearCategoryDirtyFlagsInChunks(List<PublishedCategoryEntry> entries) {
    int totalCleaned = 0;
    for (int start = 0; start < entries.size(); start += DIRTY_RESET_BATCH_SIZE) {
      int end = Math.min(start + DIRTY_RESET_BATCH_SIZE, entries.size());
      List<PublishedCategoryEntry> chunk = entries.subList(start, end);
      String locale = chunk.getFirst().id().locale();
      String[] ids = chunk.stream().map(e -> e.id().categoryId()).toArray(String[]::new);
      Long[] versions = chunk.stream().map(PublishedCategoryEntry::version).toArray(Long[]::new);

      Integer chunkCleaned =
          transactionTemplate.execute(
              _ -> executeBatchDirtyReset(MARK_CATEGORIES_CLEAN_BATCH_SQL, locale, ids, versions));

      if (chunkCleaned != null) {
        totalCleaned += chunkCleaned;
      }
    }
    return totalCleaned;
  }

  int executeBatchDirtyReset(String sql, String locale, String[] ids, Long[] versions) {
    Integer updated =
        jdbcTemplate.execute((java.sql.Connection con) -> {
          Array idArray = null;
          Array versionArray = null;
          try (PreparedStatement ps = con.prepareStatement(sql)) {
            idArray = con.createArrayOf("text", ids);
            versionArray = con.createArrayOf("bigint", versions);
            ps.setArray(1, idArray);
            ps.setArray(2, versionArray);
            ps.setString(3, locale);
            return ps.executeUpdate();
          } finally {
            freeQuietly(versionArray);
            freeQuietly(idArray);
          }
        });
    return updated != null ? updated : 0;
  }

  private static void freeQuietly(Array array) {
    if (array != null) {
      try {
        array.free();
      } catch (SQLException ex) {
        log.debug("Failed to free JDBC SQL array", ex);
      }
    }
  }

  private UploadedShard uploadShard(
      String locale, String runPrefix, String shardType, int shardNumber, ShardBuilder builder) {
    String key = "%s/sitemap-%s-%04d.xml.gz".formatted(runPrefix, shardType, shardNumber);
    byte[] compressed = gzip(builder.buildXml());

    boolean uploaded = false;
    try {
      s3Client.putObject(
          PutObjectRequest.builder()
              .bucket(s3Properties.sitemapBucket())
              .key(key)
              .contentType("application/xml")
              .contentEncoding("gzip")
              .cacheControl("public, max-age=3600")
              .build(),
          RequestBody.fromBytes(compressed));
      uploaded = true;
    } finally {
      if (!uploaded) {
        seoMetrics.recordS3UploadError(locale, "shard");
      }
    }

    return new UploadedShard(key, builder.maxLastModified());
  }

  private void uploadIndex(String locale, String indexKey, List<UploadedShard> shards) {
    String xml =
        renderIndexXml(resolveSitemapBaseUrl(baseUrl, sitemapProperties.publicBaseUrl()), shards);
    boolean uploaded = false;
    try {
      s3Client.putObject(
          PutObjectRequest.builder()
              .bucket(s3Properties.sitemapBucket())
              .key(indexKey)
              .contentType("application/xml")
              .cacheControl("public, max-age=300")
              .build(),
          RequestBody.fromString(xml, StandardCharsets.UTF_8));
      uploaded = true;
    } finally {
      if (!uploaded) {
        seoMetrics.recordS3UploadError(locale, "index");
      }
    }
  }

  static String renderIndexXml(String baseUrl, List<UploadedShard> shards) {
    String cleanBase = baseUrl.replaceAll("/+$", "");
    StringBuilder xml = new StringBuilder();
    xml.append(
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <sitemapindex xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">
        """);

    for (UploadedShard shard : shards) {
      xml.append("  <sitemap><loc>")
          .append(escapeXml(cleanBase + "/" + shard.key()))
          .append("</loc><lastmod>")
          .append(formatLastMod(shard.lastModified()))
          .append("</lastmod></sitemap>\n");
    }
    xml.append("</sitemapindex>\n");
    return xml.toString();
  }

  static String renderUrlElement(SitemapUrlItem item) {
    StringBuilder sb = new StringBuilder(220);
    sb.append("  <url>\n");
    sb.append("    <loc>").append(escapeXml(item.canonicalUrl())).append("</loc>\n");
    sb.append("    <lastmod>").append(formatLastMod(item.updatedAt())).append("</lastmod>\n");
    if (item.alternates() != null) {
      for (HreflangAlternate alternate : item.alternates()) {
        sb.append("    <xhtml:link rel=\"alternate\" hreflang=\"")
            .append(escapeXml(alternate.hreflang()))
            .append("\" href=\"")
            .append(escapeXml(alternate.href()))
            .append("\"/>\n");
      }
    }
    sb.append("  </url>\n");
    return sb.toString();
  }

  static String resolveSitemapBaseUrl(String fallbackBaseUrl, String configuredPublicBaseUrl) {
    return StringUtils.hasText(configuredPublicBaseUrl)
        ? configuredPublicBaseUrl.trim()
        : fallbackBaseUrl;
  }

  static List<String> buildShardXmlDocuments(
      List<SitemapUrlItem> items, int maxUrlsPerShard, int maxBytesPerShard) {
    List<String> shards = new ArrayList<>();
    ShardBuilder builder = new ShardBuilder(maxUrlsPerShard, maxBytesPerShard);
    for (SitemapUrlItem item : items) {
      String rendered = renderUrlElement(item);
      int elementBytes = rendered.getBytes(StandardCharsets.UTF_8).length;
      if (!builder.canFit(elementBytes)) {
        shards.add(builder.buildXml());
        builder.reset();
      }
      builder.add(rendered, elementBytes, item.updatedAt());
    }
    if (!builder.isEmpty()) {
      shards.add(builder.buildXml());
    }
    return shards;
  }

  private static Map<String, List<HreflangAlternate>> groupAlternates(
      List<LocaleAlternateProjection> rows) {
    Map<String, List<HreflangAlternate>> grouped = new HashMap<>();
    for (LocaleAlternateProjection row : rows) {
      grouped
          .computeIfAbsent(row.entityId(), _ -> new ArrayList<>())
          .add(new HreflangAlternate(LocaleSupport.toHreflang(row.locale()), row.canonicalUrl()));
    }
    grouped.values().forEach(list -> list.sort(Comparator.comparing(HreflangAlternate::hreflang)));
    return grouped;
  }

  private static String formatLastMod(Instant timestamp) {
    return DateTimeFormatter.ISO_INSTANT.format(timestamp.atOffset(ZoneOffset.UTC));
  }

  private static byte[] gzip(String content) {
    try (ByteArrayOutputStream baos = new ByteArrayOutputStream();
        GZIPOutputStream gzip = new GZIPOutputStream(baos)) {
      gzip.write(content.getBytes(StandardCharsets.UTF_8));
      gzip.finish();
      return baos.toByteArray();
    } catch (IOException e) {
      throw new UncheckedIOException("Failed to compress sitemap shard", e);
    }
  }

  static String escapeXml(String value) {
    return value
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;");
  }

  static final class ShardBuilder {
    private final int maxUrls;
    private final int maxBytes;
    private final StringBuilder body = new StringBuilder();
    private int count;
    private int byteLength = HEADER_FOOTER_BYTES;
    private Instant maxLastModified;

    ShardBuilder(int maxUrls, int maxBytes) {
      this.maxUrls = maxUrls;
      this.maxBytes = maxBytes;
    }

    boolean canFit(int elementBytes) {
      if (count == 0) {
        return true;
      }
      if (count >= maxUrls) {
        return false;
      }
      return byteLength + elementBytes <= maxBytes;
    }

    void add(String rendered, int elementBytes, Instant updatedAt) {
      body.append(rendered);
      byteLength += elementBytes;
      count++;
      if (maxLastModified == null || updatedAt.isAfter(maxLastModified)) {
        maxLastModified = updatedAt;
      }
    }

    boolean isEmpty() {
      return count == 0;
    }

    Instant maxLastModified() {
      return maxLastModified;
    }

    String buildXml() {
      return URLSET_HEADER + body + URLSET_FOOTER;
    }

    void reset() {
      body.setLength(0);
      count = 0;
      byteLength = HEADER_FOOTER_BYTES;
      maxLastModified = null;
    }
  }

  private record PublishedProductEntry(SeoPageId id, long version) {}

  private record PublishedCategoryEntry(CategorySeoPageId id, long version) {}
}
