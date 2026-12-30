package com.krishlab.categoryseo.category;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.krishlab.categoryseo.category.CategorySeoService.CategoryListItem;
import com.krishlab.categoryseo.category.CategorySeoService.CategoryUpdateRequest;
import com.krishlab.categoryseo.category.CategorySeoService.CategoryUpsertResult;
import com.krishlab.categoryseo.seo.SeoLookupProperties;
import com.krishlab.categoryseo.seo.SeoProperties;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class CategorySeoServiceTest {

  private CategorySeoPageRepository repository;
  private CategorySeoService service;

  @BeforeEach
  void setUp() {
    repository = mock(CategorySeoPageRepository.class);
    service =
        new CategorySeoService(
            repository,
            new SeoProperties("https://www.krishlab.de", "krishlab"),
            new SeoLookupProperties("1", Duration.ofSeconds(60), Duration.ofSeconds(300)),
            JsonMapper.builder().build());
  }

  @Test
  void stripsFacetAndFilterQueryParametersFromCanonicalSlugAndUrl() {
    String slug =
        service.buildCanonicalSlug("Sommerkleider & Röcke?color=red&sort=price#top", "kleider");
    String url = service.buildCanonicalUrl("de_DE", "sommerkleider?page=2&size=M");

    assertThat(slug).isEqualTo("sommerkleider-roecke");
    assertThat(url).isEqualTo("https://www.krishlab.de/de/kategorie/sommerkleider");
    assertThat(url).doesNotContain("?").doesNotContain("page=").doesNotContain("size=");
  }

  @Test
  void generatesBreadcrumbListAndItemListWithoutProductSchema() {
    JsonNode jsonLd =
        service.buildJsonLd(
            "de_DE",
            "Sommerkleider",
            "https://www.krishlab.de/de/kategorie/sommerkleider",
            "damen",
            List.of(
                new CategoryListItem(
                    "Sommerkleid Blau", "https://www.krishlab.de/de/produkt/sommerkleid-blau-1"),
                new CategoryListItem(
                    "Sommerkleid Grün", "https://www.krishlab.de/de/produkt/sommerkleid-gruen-2")));

    assertThat(jsonLd.get("@context").asString()).isEqualTo("https://schema.org/");
    JsonNode graph = jsonLd.get("@graph");
    assertThat(graph).hasSize(2);

    JsonNode breadcrumb = graph.get(0);
    assertThat(breadcrumb.get("@type").asString()).isEqualTo("BreadcrumbList");
    assertThat(breadcrumb.get("itemListElement")).hasSize(3);
    assertThat(breadcrumb.get("itemListElement").get(0).get("name").asString()).isEqualTo("Home");
    assertThat(breadcrumb.get("itemListElement").get(1).get("name").asString()).isEqualTo("damen");
    assertThat(breadcrumb.get("itemListElement").get(2).get("name").asString())
        .isEqualTo("Sommerkleider");

    JsonNode itemList = graph.get(1);
    assertThat(itemList.get("@type").asString()).isEqualTo("ItemList");
    assertThat(itemList.get("numberOfItems").asInt()).isEqualTo(2);
    assertThat(itemList.get("itemListElement").get(0).get("@type").asString())
        .isEqualTo("ListItem");
    assertThat(jsonLd.toString()).doesNotContain("\"Product\"");
  }

  @Test
  void upsertRejectsUnsupportedLocaleAndReportsStaleOutcome() {
    CategoryUpdateRequest badLocale =
        new CategoryUpdateRequest(
            "xx_XX", "kleider", "damen", "Kleider", null, List.of(), true, 1L);
    assertThatThrownBy(() -> service.upsert(badLocale))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("Unsupported locale=xx_XX");

    when(repository.upsertIfNewer(
            anyString(),
            anyString(),
            any(),
            anyString(),
            anyString(),
            anyString(),
            anyString(),
            anyString(),
            anyString(),
            anyString(),
            anyBoolean(),
            anyLong(),
            any(),
            any()))
        .thenReturn(1)
        .thenReturn(0);

    CategoryUpdateRequest valid =
        new CategoryUpdateRequest(
            "de_DE", "kleider", "damen", "Kleider", "kleider?sort=asc", List.of(), true, 2L);
    CategoryUpsertResult first = service.upsert(valid);
    CategoryUpsertResult second = service.upsert(valid);

    assertThat(first.status()).isEqualTo("UPSERTED");
    assertThat(first.canonicalUrl()).isEqualTo("https://www.krishlab.de/de/kategorie/kleider");
    assertThat(second.status()).isEqualTo("STALE_IGNORED");
  }

  @Test
  void buildsTitleIntroAndBoundedMetaDescription() {
    assertThat(service.buildTitle("Sommerkleider"))
        .isEqualTo("Sommerkleider online kaufen | krishlab");
    assertThat(service.buildIntroDescription("Kleider", null))
        .contains("Kleider")
        .contains("krishlab");
    String longName = "Sehr lange Kategorie ".repeat(15);
    assertThat(service.buildMetaDescription(longName)).hasSize(160).endsWith("...");
  }
}
