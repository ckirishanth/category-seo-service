package com.krishlab.categoryseo.sitemap;

import static org.assertj.core.api.Assertions.assertThat;

import com.krishlab.categoryseo.TestcontainersConfiguration;
import com.krishlab.categoryseo.category.CategorySeoPageId;
import com.krishlab.categoryseo.category.CategorySeoPageRepository;
import com.krishlab.categoryseo.seo.ProductLifecycleStatus;
import com.krishlab.categoryseo.seo.SeoPageId;
import com.krishlab.categoryseo.seo.SeoPageRepository;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

@Import(TestcontainersConfiguration.class)
@ActiveProfiles("local")
@SpringBootTest
class SitemapBatchResetIntegrationTest {

  @Autowired private SeoPageRepository repository;

  @Autowired private CategorySeoPageRepository categoryRepository;

  @Autowired private SitemapPublisherService publisherService;

  @Autowired private TransactionTemplate transactionTemplate;

  @BeforeEach
  void setUp() {
    repository.deleteAllInBatch();
    categoryRepository.deleteAllInBatch();
  }

  @Test
  void unnestBatchDirtyResetClearsUnchangedVersionAndKeepsBumpedRowDirty() {
    Instant now = Instant.now();
    transactionTemplate.executeWithoutResult(tx -> {
      repository.upsertIfNewer(
          "de_DE",
          "batch-unchanged",
          "kleider",
          "slug-batch-unchanged",
          "https://www.krishlab.de/de/produkt/slug-batch-unchanged",
          "Meta",
          "{\"@type\":\"Product\"}",
          true,
          ProductLifecycleStatus.IN_STOCK.name(),
          "krishlab",
          null,
          null,
          "EUR",
          1L,
          UUID.randomUUID(),
          now);
      repository.upsertIfNewer(
          "de_DE",
          "batch-bumped",
          "kleider",
          "slug-batch-bumped-v2",
          "https://www.krishlab.de/de/produkt/slug-batch-bumped-v2",
          "Meta",
          "{\"@type\":\"Product\"}",
          true,
          ProductLifecycleStatus.IN_STOCK.name(),
          "krishlab",
          null,
          null,
          "EUR",
          2L,
          UUID.randomUUID(),
          now.plusSeconds(5));
    });

    Integer updated =
        transactionTemplate.execute(tx ->
            publisherService.executeBatchDirtyReset(
                SitemapPublisherService.MARK_PRODUCTS_CLEAN_BATCH_SQL,
                "de_DE",
                new String[] {"batch-unchanged", "batch-bumped"},
                new Long[] {1L, 1L}));

    assertThat(updated).isEqualTo(1);
    assertThat(
            repository
                .findById(new SeoPageId("de_DE", "batch-unchanged"))
                .orElseThrow()
                .isSitemapDirty())
        .isFalse();
    assertThat(
            repository
                .findById(new SeoPageId("de_DE", "batch-bumped"))
                .orElseThrow()
                .isSitemapDirty())
        .isTrue();
  }

  @Test
  void unnestCategoryBatchDirtyResetClearsUnchangedVersionAndKeepsBumpedRowDirty() {
    Instant now = Instant.now();
    transactionTemplate.executeWithoutResult(tx -> {
      categoryRepository.upsertIfNewer(
          "de_DE",
          "cat-unchanged",
          null,
          "Title",
          "H1",
          "Intro",
          "slug-cat-unchanged",
          "https://www.krishlab.de/de/kategorie/slug-cat-unchanged",
          "Meta",
          "{}",
          true,
          1L,
          UUID.randomUUID(),
          now);
      categoryRepository.upsertIfNewer(
          "de_DE",
          "cat-bumped",
          null,
          "Title",
          "H1",
          "Intro",
          "slug-cat-bumped-v2",
          "https://www.krishlab.de/de/kategorie/slug-cat-bumped-v2",
          "Meta",
          "{}",
          true,
          2L,
          UUID.randomUUID(),
          now.plusSeconds(5));
    });

    Integer updated =
        transactionTemplate.execute(tx ->
            publisherService.executeBatchDirtyReset(
                SitemapPublisherService.MARK_CATEGORIES_CLEAN_BATCH_SQL,
                "de_DE",
                new String[] {"cat-unchanged", "cat-bumped"},
                new Long[] {1L, 1L}));

    assertThat(updated).isEqualTo(1);
    assertThat(
            categoryRepository
                .findById(new CategorySeoPageId("de_DE", "cat-unchanged"))
                .orElseThrow()
                .isSitemapDirty())
        .isFalse();
    assertThat(
            categoryRepository
                .findById(new CategorySeoPageId("de_DE", "cat-bumped"))
                .orElseThrow()
                .isSitemapDirty())
        .isTrue();
  }
}
