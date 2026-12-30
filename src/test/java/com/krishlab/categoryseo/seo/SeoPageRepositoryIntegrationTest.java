package com.krishlab.categoryseo.seo;

import static org.assertj.core.api.Assertions.assertThat;

import com.krishlab.categoryseo.TestcontainersConfiguration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Limit;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

@Import(TestcontainersConfiguration.class)
@ActiveProfiles("local")
@SpringBootTest
@Transactional
class SeoPageRepositoryIntegrationTest {

  @Autowired private SeoPageRepository repository;

  @Autowired private SeoRedirectRepository redirectRepository;

  @BeforeEach
  void cleanDatabase() {
    redirectRepository.deleteAllInBatch();
    repository.deleteAllInBatch();
  }

  @Test
  void upsertIfNewerEnforcesMonotonicEventOrdering() {
    Instant now = Instant.now();

    int inserted =
        repository.upsertIfNewer(
            "de_DE",
            "sku-100",
            "kleider",
            "kleid-v2-sku-100",
            "https://www.krishlab.de/de/produkt/kleid-v2-sku-100",
            "Meta v2",
            "{\"@type\":\"Product\",\"name\":\"v2\"}",
            true,
            2L,
            UUID.randomUUID(),
            now);

    assertThat(inserted).isEqualTo(1);

    int staleUpdate =
        repository.upsertIfNewer(
            "de_DE",
            "sku-100",
            "kleider",
            "kleid-v1-sku-100",
            "https://www.krishlab.de/de/produkt/kleid-v1-sku-100",
            "Meta v1",
            "{\"@type\":\"Product\",\"name\":\"v1\"}",
            true,
            1L,
            UUID.randomUUID(),
            now);

    int duplicateUpdate =
        repository.upsertIfNewer(
            "de_DE",
            "sku-100",
            "kleider",
            "kleid-v2-dup-sku-100",
            "https://www.krishlab.de/de/produkt/kleid-v2-dup-sku-100",
            "Meta v2 dup",
            "{\"@type\":\"Product\",\"name\":\"v2dup\"}",
            true,
            2L,
            UUID.randomUUID(),
            now);

    assertThat(staleUpdate).isZero();
    assertThat(duplicateUpdate).isZero();

    SeoPage persisted = repository.findById(new SeoPageId("de_DE", "sku-100")).orElseThrow();
    assertThat(persisted.getLastEventVersion()).isEqualTo(2L);
    assertThat(persisted.getCanonicalSlug()).isEqualTo("kleid-v2-sku-100");

    int newerUpdate =
        repository.upsertIfNewer(
            "de_DE",
            "sku-100",
            "kleider",
            "kleid-v3-sku-100",
            "https://www.krishlab.de/de/produkt/kleid-v3-sku-100",
            "Meta v3",
            "{\"@type\":\"Product\",\"name\":\"v3\"}",
            true,
            3L,
            UUID.randomUUID(),
            now.plusSeconds(5));

    assertThat(newerUpdate).isEqualTo(1);
    SeoPage updated = repository.findById(new SeoPageId("de_DE", "sku-100")).orElseThrow();
    assertThat(updated.getLastEventVersion()).isEqualTo(3L);
    assertThat(updated.getCanonicalSlug()).isEqualTo("kleid-v3-sku-100");
    assertThat(updated.isSitemapDirty()).isTrue();
  }

  @Test
  void findNextActiveBatchPaginatesByKeysetAndSkipsOutOfStock() {
    Instant now = Instant.now();
    insertPage("de_DE", "p-001", true, 1L, now);
    insertPage("de_DE", "p-002", false, 1L, now);
    insertPage("de_DE", "p-003", true, 1L, now);
    insertPage("de_DE", "p-004", true, 1L, now);

    List<SitemapEntry> firstBatch = repository.findNextActiveBatch("de_DE", "", Limit.of(2));
    assertThat(firstBatch).extracting(SitemapEntry::productId).containsExactly("p-001", "p-003");

    List<SitemapEntry> secondBatch =
        repository.findNextActiveBatch("de_DE", firstBatch.getLast().productId(), Limit.of(2));
    assertThat(secondBatch).extracting(SitemapEntry::productId).containsExactly("p-004");
  }

  @Test
  void markPublishedIfUnchangedResetsDirtyFlagOnlyWhenVersionMatches() {
    Instant now = Instant.now();
    insertPage("de_DE", "p-100", true, 5L, now);
    SeoPageId id = new SeoPageId("de_DE", "p-100");

    assertThat(repository.existsById_LocaleAndSitemapDirtyTrue("de_DE")).isTrue();
    assertThat(repository.markPublishedIfUnchanged(id, 4L)).isZero();
    assertThat(repository.existsById_LocaleAndSitemapDirtyTrue("de_DE")).isTrue();

    assertThat(repository.markPublishedIfUnchanged(id, 5L)).isEqualTo(1);
    assertThat(repository.existsById_LocaleAndSitemapDirtyTrue("de_DE")).isFalse();

    SeoPage cleaned = repository.findById(id).orElseThrow();
    assertThat(cleaned.isSitemapDirty()).isFalse();
    assertThat(cleaned.getVersion()).isEqualTo(1L);
  }

  @Test
  void upsertRedirectIgnoresStaleTimestampOverwrite() {
    Instant newer = Instant.parse("2026-12-21T12:00:00Z");
    Instant older = newer.minusSeconds(60);

    int inserted =
        redirectRepository.upsertRedirect(
            "de_DE",
            "old-slug",
            "newest-slug",
            "sku-1",
            "https://www.krishlab.de/de/produkt/newest-slug",
            newer);
    int stale =
        redirectRepository.upsertRedirect(
            "de_DE",
            "old-slug",
            "stale-slug",
            "sku-1",
            "https://www.krishlab.de/de/produkt/stale-slug",
            older);

    assertThat(inserted).isEqualTo(1);
    assertThat(stale).isZero();
    SeoRedirect persisted =
        redirectRepository.findById(new SeoRedirectId("de_DE", "old-slug")).orElseThrow();
    assertThat(persisted.getNewSlug()).isEqualTo("newest-slug");
  }

  @Test
  void findByIdForUpdateLoadsExistingRowWithWriteLock() {
    Instant now = Instant.now();
    insertPage("de_DE", "sku-lock", true, 1L, now);

    SeoPage locked = repository.findByIdForUpdate(new SeoPageId("de_DE", "sku-lock")).orElseThrow();
    assertThat(locked.getCanonicalSlug()).isEqualTo("slug-sku-lock");
  }

  private void insertPage(
      String locale, String productId, boolean inStock, long eventVersion, Instant now) {
    repository.upsertIfNewer(
        locale,
        productId,
        "kleider",
        "slug-" + productId,
        "https://www.krishlab.de/de/produkt/slug-" + productId,
        "Meta " + productId,
        "{\"@type\":\"Product\"}",
        inStock,
        eventVersion,
        UUID.randomUUID(),
        now);
  }
}
