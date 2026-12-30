package com.krishlab.categoryseo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.krishlab.categoryseo.category.CategorySeoPageRepository;
import com.krishlab.categoryseo.category.CategorySeoService;
import com.krishlab.categoryseo.category.CategorySeoService.CategoryUpdateRequest;
import com.krishlab.categoryseo.config.SeoMetrics;
import com.krishlab.categoryseo.seo.ProductLifecycleStatus;
import com.krishlab.categoryseo.seo.SeoPageId;
import com.krishlab.categoryseo.seo.SeoPageRepository;
import com.krishlab.categoryseo.sitemap.S3Properties;
import com.krishlab.categoryseo.sitemap.SitemapController;
import com.krishlab.categoryseo.sitemap.SitemapPublishLock;
import com.krishlab.categoryseo.sitemap.SitemapPublisherService;
import com.krishlab.categoryseo.sitemap.SitemapPublisherService.PublishSummary;
import com.krishlab.categoryseo.sitemap.SitemapXmlRenderingTest;
import io.micrometer.core.instrument.MeterRegistry;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.zip.GZIPInputStream;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;
import org.w3c.dom.Document;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Import(TestcontainersConfiguration.class)
@ActiveProfiles("local")
@SpringBootTest(properties = "seo.sitemap.max-urls-per-shard=2")
class SitemapPublisherIntegrationTest {

  @Autowired private WebApplicationContext webApplicationContext;

  @Autowired private SeoPageRepository repository;

  @Autowired private CategorySeoPageRepository categoryRepository;

  @Autowired private CategorySeoService categorySeoService;

  @MockitoSpyBean private S3Client s3Client;

  @Autowired private S3Properties s3Properties;

  @Autowired private TransactionTemplate transactionTemplate;

  @Autowired private DataSource dataSource;

  @Autowired private SitemapPublishLock publishLock;

  @Autowired private SitemapPublisherService publisherService;

  @Autowired private MeterRegistry meterRegistry;

  private final JsonMapper jsonMapper = JsonMapper.builder().build();
  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).build();
    repository.deleteAllInBatch();
    categoryRepository.deleteAllInBatch();
  }

  @Test
  void publishGeneratesVersionedProductAndCategoryShardsWithHreflangAndShortCircuitsWhenClean()
      throws Exception {
    Instant now = Instant.parse("2026-12-19T10:15:00Z");
    seedPage("de_DE", "p-001", ProductLifecycleStatus.IN_STOCK, now);
    seedPage("at_AT", "p-001", ProductLifecycleStatus.IN_STOCK, now);
    seedPage(
        "ch_DE",
        "p-001",
        ProductLifecycleStatus.DISCONTINUED,
        now); // must be excluded from hreflang
    seedPage("de_DE", "p-002", ProductLifecycleStatus.IN_STOCK, now);
    seedPage("de_DE", "p-003", ProductLifecycleStatus.IN_STOCK, now);
    seedPage("de_DE", "p-004", ProductLifecycleStatus.OUT_OF_STOCK, now);
    seedPage("de_DE", "p-005", ProductLifecycleStatus.DISCONTINUED, now);

    categorySeoService.upsert(
        new CategoryUpdateRequest(
            "de_DE", "kleider", "damen", "Kleider", "kleider?color=red", List.of(), true, 1L));
    categorySeoService.upsert(
        new CategoryUpdateRequest(
            "at_AT", "kleider", "damen", "Kleider", "kleider", List.of(), true, 1L));

    double publishedBefore =
        meterRegistry
            .counter(SeoMetrics.SITEMAP_PUBLISH_RUNS, "locale", "de_DE", "outcome", "published")
            .count();
    double idleBefore =
        meterRegistry
            .counter(
                SeoMetrics.SITEMAP_PUBLISH_RUNS, "locale", "de_DE", "outcome", "skipped_no_changes")
            .count();
    double urlsBefore =
        meterRegistry.counter(SeoMetrics.SITEMAP_URLS_PUBLISHED, "locale", "de_DE").count();

    MvcResult result =
        mockMvc
            .perform(
                post("/api/v1/sitemaps/de_DE/publish")
                    .header(SitemapController.ADMIN_API_KEY_HEADER, "local-dev-admin-key"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.locale").value("de_DE"))
            .andExpect(jsonPath("$.productShardsPublished").value(2))
            .andExpect(jsonPath("$.categoryShardsPublished").value(1))
            .andExpect(jsonPath("$.shardsPublished").value(3))
            .andExpect(jsonPath("$.productUrlsPublished").value(3))
            .andExpect(jsonPath("$.categoryUrlsPublished").value(1))
            .andExpect(jsonPath("$.urlsPublished").value(4))
            .andExpect(jsonPath("$.rowsMarkedClean").value(6))
            .andExpect(jsonPath("$.indexKey").value("sitemaps/de_DE/sitemap-index.xml"))
            .andExpect(jsonPath("$.skippedNoChanges").value(false))
            .andExpect(jsonPath("$.skippedLocked").value(false))
            .andReturn();

    JsonNode summary =
        jsonMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    String runPrefix = summary.get("runPrefix").asString();
    assertThat(runPrefix).matches("^sitemaps/de_DE/runs/\\d{8}T\\d{6}Z$");

    String bucket = s3Properties.sitemapBucket();
    String productShard1 = readGzippedObject(bucket, runPrefix + "/sitemap-products-0001.xml.gz");
    String productShard2 = readGzippedObject(bucket, runPrefix + "/sitemap-products-0002.xml.gz");
    String categoryShard1 =
        readGzippedObject(bucket, runPrefix + "/sitemap-categories-0001.xml.gz");
    String indexXml =
        s3Client
            .getObjectAsBytes(
                GetObjectRequest.builder()
                    .bucket(bucket)
                    .key("sitemaps/de_DE/sitemap-index.xml")
                    .build())
            .asUtf8String();

    assertThat(productShard1)
        .contains("xmlns:xhtml=\"http://www.w3.org/1999/xhtml\"")
        .contains("https://www.krishlab.de/de/produkt/slug-p-001")
        .contains(
            "<xhtml:link rel=\"alternate\" hreflang=\"de-AT\" href=\"https://www.krishlab.de/at/produkt/slug-p-001\"/>")
        .contains(
            "<xhtml:link rel=\"alternate\" hreflang=\"de-DE\" href=\"https://www.krishlab.de/de/produkt/slug-p-001\"/>")
        .doesNotContain("hreflang=\"de-CH\"")
        .contains("https://www.krishlab.de/de/produkt/slug-p-002")
        .doesNotContain("slug-p-003")
        .doesNotContain("slug-p-004")
        .doesNotContain("slug-p-005");

    assertThat(productShard2)
        .contains("https://www.krishlab.de/de/produkt/slug-p-003")
        .doesNotContain("slug-p-004")
        .doesNotContain("slug-p-005");

    assertThat(categoryShard1)
        .contains("xmlns:xhtml=\"http://www.w3.org/1999/xhtml\"")
        .contains("https://www.krishlab.de/de/kategorie/kleider")
        .contains(
            "<xhtml:link rel=\"alternate\" hreflang=\"de-AT\" href=\"https://www.krishlab.de/at/kategorie/kleider\"/>")
        .contains(
            "<xhtml:link rel=\"alternate\" hreflang=\"de-DE\" href=\"https://www.krishlab.de/de/kategorie/kleider\"/>");

    assertThat(indexXml)
        .contains("<sitemapindex xmlns=\"http://www.sitemaps.org/schemas/sitemap/0.9\">")
        .contains("https://www.krishlab.de/" + runPrefix + "/sitemap-products-0001.xml.gz")
        .contains("https://www.krishlab.de/" + runPrefix + "/sitemap-products-0002.xml.gz")
        .contains("https://www.krishlab.de/" + runPrefix + "/sitemap-categories-0001.xml.gz")
        .contains("<lastmod>2026-12-19T10:15:00Z</lastmod>");

    for (String shardXml : List.of(productShard1, productShard2, categoryShard1)) {
      Document shardDoc = SitemapXmlRenderingTest.parseNamespaceAwareXml(shardXml);
      assertThat(shardDoc.getDocumentElement().getLocalName()).isEqualTo("urlset");
      assertThat(shardDoc.getDocumentElement().getNamespaceURI())
          .isEqualTo(SitemapXmlRenderingTest.SITEMAP_NS);
    }
    Document indexDoc = SitemapXmlRenderingTest.parseNamespaceAwareXml(indexXml);
    assertThat(indexDoc.getDocumentElement().getLocalName()).isEqualTo("sitemapindex");
    assertThat(indexDoc.getDocumentElement().getNamespaceURI())
        .isEqualTo(SitemapXmlRenderingTest.SITEMAP_NS);
    assertThat(
            indexDoc
                .getElementsByTagNameNS(SitemapXmlRenderingTest.SITEMAP_NS, "sitemap")
                .getLength())
        .isEqualTo(3);

    mockMvc
        .perform(
            post("/api/v1/sitemaps/de_DE/publish")
                .header(SitemapController.ADMIN_API_KEY_HEADER, "local-dev-admin-key"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.shardsPublished").value(0))
        .andExpect(jsonPath("$.urlsPublished").value(0))
        .andExpect(jsonPath("$.rowsMarkedClean").value(0))
        .andExpect(jsonPath("$.skippedNoChanges").value(true))
        .andExpect(jsonPath("$.skippedLocked").value(false));

    assertThat(
            meterRegistry
                .counter(SeoMetrics.SITEMAP_PUBLISH_RUNS, "locale", "de_DE", "outcome", "published")
                .count())
        .isEqualTo(publishedBefore + 1.0);
    assertThat(
            meterRegistry
                .counter(
                    SeoMetrics.SITEMAP_PUBLISH_RUNS,
                    "locale",
                    "de_DE",
                    "outcome",
                    "skipped_no_changes")
                .count())
        .isEqualTo(idleBefore + 1.0);
    assertThat(meterRegistry.counter(SeoMetrics.SITEMAP_URLS_PUBLISHED, "locale", "de_DE").count())
        .isEqualTo(urlsBefore + 4.0);
  }

  @Test
  void publishSkipsWhenPostgreSqlAdvisoryLockAlreadyHeldForLocale() throws Exception {
    seedPage("de_DE", "p-lock", ProductLifecycleStatus.IN_STOCK, Instant.now());
    long lockKey = SitemapPublishLock.computeLockKey("de_DE");
    double skippedLockedBefore =
        meterRegistry
            .counter(
                SeoMetrics.SITEMAP_PUBLISH_RUNS, "locale", "de_DE", "outcome", "skipped_locked")
            .count();

    try (Connection holder = dataSource.getConnection()) {
      try (PreparedStatement lockStmt = holder.prepareStatement("SELECT pg_try_advisory_lock(?)")) {
        lockStmt.setLong(1, lockKey);
        try (ResultSet rs = lockStmt.executeQuery()) {
          assertThat(rs.next() && rs.getBoolean(1)).isTrue();
        }
      }
      try {
        mockMvc
            .perform(
                post("/api/v1/sitemaps/de_DE/publish")
                    .header(SitemapController.ADMIN_API_KEY_HEADER, "local-dev-admin-key"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.locale").value("de_DE"))
            .andExpect(jsonPath("$.shardsPublished").value(0))
            .andExpect(jsonPath("$.urlsPublished").value(0))
            .andExpect(jsonPath("$.rowsMarkedClean").value(0))
            .andExpect(jsonPath("$.skippedNoChanges").value(false))
            .andExpect(jsonPath("$.skippedLocked").value(true));
      } finally {
        try (PreparedStatement unlockStmt =
            holder.prepareStatement("SELECT pg_advisory_unlock(?)")) {
          unlockStmt.setLong(1, lockKey);
          unlockStmt.executeQuery();
        }
      }
    }

    assertThat(
            meterRegistry
                .counter(
                    SeoMetrics.SITEMAP_PUBLISH_RUNS, "locale", "de_DE", "outcome", "skipped_locked")
                .count())
        .isEqualTo(skippedLockedBefore + 1.0);
    assertThat(repository.existsById_LocaleAndSitemapDirtyTrue("de_DE")).isTrue();
  }

  @Test
  void batchDirtyResetPreservesRowWithNewerVersion() {
    Instant now = Instant.now();
    seedPage("de_DE", "p-unchanged", ProductLifecycleStatus.IN_STOCK, now);
    seedPage("de_DE", "p-bumped", ProductLifecycleStatus.IN_STOCK, now);

    // Simulate concurrent update bumping p-bumped from v1 -> v2 while export ran
    transactionTemplate.executeWithoutResult(tx ->
        repository.upsertIfNewer(
            "de_DE",
            "p-bumped",
            "kleider",
            "slug-p-bumped-v2",
            "https://www.krishlab.de/de/produkt/slug-p-bumped-v2",
            "Updated meta",
            "{\"@type\":\"Product\"}",
            true,
            2L,
            UUID.randomUUID(),
            now.plusSeconds(5)));

    // Force-clean both as if exported at v1 via a direct publish mock / batch call
    // Verify unchanged v1 clears while bumped v2 remains dirty via repository state.
    Integer cleaned =
        transactionTemplate.execute(tx ->
            repository.markPublishedIfUnchanged(new SeoPageId("de_DE", "p-unchanged"), 1L)
                + repository.markPublishedIfUnchanged(new SeoPageId("de_DE", "p-bumped"), 1L));

    assertThat(cleaned).isEqualTo(1);
    assertThat(
            repository
                .findById(new SeoPageId("de_DE", "p-unchanged"))
                .orElseThrow()
                .isSitemapDirty())
        .isFalse();
    assertThat(
            repository.findById(new SeoPageId("de_DE", "p-bumped")).orElseThrow().isSitemapDirty())
        .isTrue();
  }

  @Test
  void concurrentAdvisoryLockAllowsOnlyOneWorkerPerLocale() throws Exception {
    CountDownLatch holderAcquired = new CountDownLatch(1);
    CountDownLatch releaseHolder = new CountDownLatch(1);
    CountDownLatch contenderDone = new CountDownLatch(1);

    try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
      Future<Boolean> holder =
          pool.submit(() ->
              publishLock
                  .tryWithLock(
                      "fr_FR",
                      () -> {
                        holderAcquired.countDown();
                        try {
                          releaseHolder.await();
                        } catch (InterruptedException ex) {
                          Thread.currentThread().interrupt();
                        }
                        return true;
                      })
                  .isPresent());

      holderAcquired.await();

      Future<PublishSummary> contender =
          pool.submit(() -> {
            try {
              return publisherService.publishForLocale("fr_FR", true);
            } finally {
              contenderDone.countDown();
            }
          });

      contenderDone.await();
      releaseHolder.countDown();

      assertThat(holder.get()).isTrue();
      assertThat(contender.get().skippedLocked()).isTrue();
    }
  }

  @Test
  void failedShardUploadKeepsLiveIndexUnchangedRowsDirtyAndReleasesLock() {
    Instant baselineTime = Instant.parse("2026-12-19T08:00:00Z");
    seedPage("de_DE", "p-shard-base", ProductLifecycleStatus.IN_STOCK, baselineTime);

    PublishSummary baseline = publisherService.publishForLocale("de_DE", false);
    assertThat(baseline.skippedNoChanges()).isFalse();
    assertThat(baseline.skippedLocked()).isFalse();

    String bucket = s3Properties.sitemapBucket();
    String indexKey = "sitemaps/de_DE/sitemap-index.xml";
    String baselineIndexXml =
        s3Client
            .getObjectAsBytes(GetObjectRequest.builder().bucket(bucket).key(indexKey).build())
            .asUtf8String();

    seedPage(
        "de_DE", "p-shard-fail", ProductLifecycleStatus.IN_STOCK, baselineTime.plusSeconds(60));

    try {
      doThrow(
              S3Exception.builder()
                  .message("simulated shard upload failure")
                  .statusCode(500)
                  .build())
          .when(s3Client)
          .putObject(
              argThat((PutObjectRequest req) ->
                  req != null && req.key().contains("/sitemap-products-")),
              any(RequestBody.class));

      assertThatThrownBy(() -> publisherService.publishForLocale("de_DE", false))
          .isInstanceOf(S3Exception.class)
          .hasMessageContaining("simulated shard upload failure");
    } finally {
      reset(s3Client);
    }

    String indexAfterFailure =
        s3Client
            .getObjectAsBytes(GetObjectRequest.builder().bucket(bucket).key(indexKey).build())
            .asUtf8String();
    assertThat(indexAfterFailure).isEqualTo(baselineIndexXml);
    assertThat(
            repository
                .findById(new SeoPageId("de_DE", "p-shard-fail"))
                .orElseThrow()
                .isSitemapDirty())
        .isTrue();

    PublishSummary recovery = publisherService.publishForLocale("de_DE", false);
    assertThat(recovery.skippedLocked()).isFalse();
    assertThat(recovery.skippedNoChanges()).isFalse();
    assertThat(
            repository
                .findById(new SeoPageId("de_DE", "p-shard-fail"))
                .orElseThrow()
                .isSitemapDirty())
        .isFalse();
    assertThat(repository.existsById_LocaleAndSitemapDirtyTrue("de_DE")).isFalse();
  }

  @Test
  void failedIndexUploadKeepsLiveIndexUnchangedRowsDirtyAndReleasesLock() {
    Instant baselineTime = Instant.parse("2026-12-19T09:00:00Z");
    seedPage("de_DE", "p-index-base", ProductLifecycleStatus.IN_STOCK, baselineTime);

    PublishSummary baseline = publisherService.publishForLocale("de_DE", false);
    assertThat(baseline.skippedNoChanges()).isFalse();
    assertThat(baseline.skippedLocked()).isFalse();

    String bucket = s3Properties.sitemapBucket();
    String indexKey = "sitemaps/de_DE/sitemap-index.xml";
    String baselineIndexXml =
        s3Client
            .getObjectAsBytes(GetObjectRequest.builder().bucket(bucket).key(indexKey).build())
            .asUtf8String();

    seedPage(
        "de_DE", "p-index-fail", ProductLifecycleStatus.IN_STOCK, baselineTime.plusSeconds(60));

    try {
      doThrow(
              S3Exception.builder()
                  .message("simulated index upload failure")
                  .statusCode(500)
                  .build())
          .when(s3Client)
          .putObject(
              argThat((PutObjectRequest req) -> req != null && indexKey.equals(req.key())),
              any(RequestBody.class));

      assertThatThrownBy(() -> publisherService.publishForLocale("de_DE", false))
          .isInstanceOf(S3Exception.class)
          .hasMessageContaining("simulated index upload failure");
    } finally {
      reset(s3Client);
    }

    String indexAfterFailure =
        s3Client
            .getObjectAsBytes(GetObjectRequest.builder().bucket(bucket).key(indexKey).build())
            .asUtf8String();
    assertThat(indexAfterFailure).isEqualTo(baselineIndexXml);
    assertThat(
            repository
                .findById(new SeoPageId("de_DE", "p-index-fail"))
                .orElseThrow()
                .isSitemapDirty())
        .isTrue();

    PublishSummary recovery = publisherService.publishForLocale("de_DE", false);
    assertThat(recovery.skippedLocked()).isFalse();
    assertThat(recovery.skippedNoChanges()).isFalse();
    assertThat(
            repository
                .findById(new SeoPageId("de_DE", "p-index-fail"))
                .orElseThrow()
                .isSitemapDirty())
        .isFalse();
    assertThat(repository.existsById_LocaleAndSitemapDirtyTrue("de_DE")).isFalse();
    String indexAfterRecovery =
        s3Client
            .getObjectAsBytes(GetObjectRequest.builder().bucket(bucket).key(indexKey).build())
            .asUtf8String();
    assertThat(indexAfterRecovery).contains(recovery.runPrefix());
  }

  private void seedPage(
      String locale, String productId, ProductLifecycleStatus status, Instant now) {
    String prefix = locale.substring(0, 2);
    String currency = "ch_DE".equals(locale) ? "CHF" : "EUR";
    transactionTemplate.executeWithoutResult(tx ->
        repository.upsertIfNewer(
            locale,
            productId,
            "kleider",
            "slug-" + productId,
            "https://www.krishlab.de/" + prefix + "/produkt/slug-" + productId,
            "Meta description for " + productId,
            "{\"@type\":\"Product\",\"sku\":\"" + productId + "\"}",
            status.isInStock(),
            status.name(),
            "krishlab",
            null,
            null,
            currency,
            1L,
            UUID.randomUUID(),
            now));
  }

  private String readGzippedObject(String bucket, String key) throws IOException {
    byte[] gzBytes =
        s3Client
            .getObjectAsBytes(GetObjectRequest.builder().bucket(bucket).key(key).build())
            .asByteArray();
    try (GZIPInputStream gzip = new GZIPInputStream(new ByteArrayInputStream(gzBytes))) {
      return new String(gzip.readAllBytes(), StandardCharsets.UTF_8);
    }
  }
}
