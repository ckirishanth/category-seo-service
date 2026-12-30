package com.krishlab.categoryseo.seo;

import static org.hamcrest.Matchers.matchesPattern;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.krishlab.categoryseo.category.CategorySeoResponse;
import com.krishlab.categoryseo.category.CategorySeoService;
import com.krishlab.categoryseo.config.GlobalExceptionHandler;
import com.krishlab.categoryseo.sitemap.SitemapProperties;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;

class SeoLookupControllerTest {

  private SeoPageRepository repository;
  private SeoRedirectRepository redirectRepository;
  private CategorySeoService categorySeoService;
  private MockMvc mockMvc;
  private String expectedETag;

  @BeforeEach
  void setUp() {
    repository = mock(SeoPageRepository.class);
    redirectRepository = mock(SeoRedirectRepository.class);
    categorySeoService = mock(CategorySeoService.class);
    SeoLookupProperties properties =
        new SeoLookupProperties("1", Duration.ofSeconds(60), Duration.ofSeconds(300));
    SitemapProperties sitemapProperties = new SitemapProperties(50_000, "0 */15 * * * *", false);
    SeoLookupService service =
        new SeoLookupService(repository, redirectRepository, properties, sitemapProperties);
    mockMvc =
        MockMvcBuilders.standaloneSetup(new SeoLookupController(service, categorySeoService))
            .setControllerAdvice(new GlobalExceptionHandler())
            .build();

    Instant updatedAt = Instant.parse("2026-12-18T12:00:00.456Z");
    SeoPage page =
        SeoPage.create(
            new SeoPageId("de_DE", "945120"),
            "kleider",
            "sommerkleid-945120",
            "https://www.krishlab.de/de/produkt/sommerkleid-945120",
            "Sommerkleid in der Kategorie kleider – jetzt online entdecken bei krishlab.",
            JsonMapper.builder().build().readTree("{\"@type\":\"Product\",\"sku\":\"945120\"}"),
            true,
            1L,
            UUID.randomUUID(),
            updatedAt);

    when(repository.findById(new SeoPageId("de_DE", "945120"))).thenReturn(Optional.of(page));
    when(repository.findIndexableAlternatesByProductId(eq("945120"), anyBoolean()))
        .thenReturn(
            List.of(
                new LocaleAlternateProjection(
                    "945120", "de_DE", "https://www.krishlab.de/de/produkt/sommerkleid-945120"),
                new LocaleAlternateProjection(
                    "945120", "at_AT", "https://www.krishlab.de/at/produkt/sommerkleid-945120")));
    expectedETag = ETagSupport.computeStrongETag("de_DE", "945120", 1L, updatedAt, "1");
  }

  @Test
  void returns200WithSingleQuotedETagAlternatesAndCacheControl() throws Exception {
    mockMvc
        .perform(get("/api/v1/seo/de_DE/products/945120"))
        .andExpect(status().isOk())
        .andExpect(header().string(HttpHeaders.ETAG, expectedETag))
        .andExpect(header().string(HttpHeaders.ETAG, matchesPattern("^\"[0-9a-f]{32}\"$")))
        .andExpect(
            header()
                .string(
                    HttpHeaders.CACHE_CONTROL, "max-age=60, public, stale-while-revalidate=300"))
        .andExpect(header().exists(HttpHeaders.LAST_MODIFIED))
        .andExpect(jsonPath("$.locale").value("de_DE"))
        .andExpect(jsonPath("$.productId").value("945120"))
        .andExpect(jsonPath("$.lifecycleStatus").value("IN_STOCK"))
        .andExpect(jsonPath("$.indexable").value(true))
        .andExpect(jsonPath("$.alternates.length()").value(2))
        .andExpect(jsonPath("$.alternates[0].hreflang").value("de-AT"))
        .andExpect(jsonPath("$.alternates[1].hreflang").value("de-DE"));
  }

  @Test
  void returns410GoneForDiscontinuedProduct() throws Exception {
    SeoPage gone =
        SeoPage.create(
            new SeoPageId("de_DE", "gone-1"),
            "kleider",
            "alt-gone-1",
            "https://www.krishlab.de/de/produkt/alt-gone-1",
            "Meta",
            JsonMapper.builder().build().readTree("{\"@type\":\"Product\"}"),
            ProductLifecycleStatus.DISCONTINUED,
            "krishlab",
            null,
            null,
            "EUR",
            2L,
            UUID.randomUUID(),
            Instant.now());
    when(repository.findById(new SeoPageId("de_DE", "gone-1"))).thenReturn(Optional.of(gone));

    mockMvc
        .perform(get("/api/v1/seo/de_DE/products/gone-1"))
        .andExpect(status().isGone())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.status").value(410))
        .andExpect(jsonPath("$.title").value("Product Discontinued"));
  }

  @Test
  void resolvesRedirectsAndReturns404WhenMissing() throws Exception {
    SeoRedirect redirect =
        new SeoRedirect(
            new SeoRedirectId("de_DE", "old-slug-1"),
            "new-slug-1",
            "1",
            "https://www.krishlab.de/de/produkt/new-slug-1",
            Instant.parse("2026-12-19T12:00:00Z"));
    when(redirectRepository.findById(new SeoRedirectId("de_DE", "old-slug-1")))
        .thenReturn(Optional.of(redirect));
    when(redirectRepository.findById(new SeoRedirectId("de_DE", "missing-slug")))
        .thenReturn(Optional.empty());

    mockMvc
        .perform(get("/api/v1/seo/de_DE/redirects/old-slug-1"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.statusCode").value(301))
        .andExpect(jsonPath("$.oldSlug").value("old-slug-1"))
        .andExpect(jsonPath("$.newSlug").value("new-slug-1"))
        .andExpect(
            jsonPath("$.canonicalUrl").value("https://www.krishlab.de/de/produkt/new-slug-1"));

    mockMvc
        .perform(get("/api/v1/seo/de_DE/redirects/missing-slug"))
        .andExpect(status().isNotFound())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.status").value(404));
  }

  @Test
  void returnsCategorySeoWithETagAnd304Support() throws Exception {
    Instant catUpdated = Instant.parse("2026-12-19T10:00:00Z");
    String catETag = ETagSupport.computeStrongETag("cat:de_DE", "kleider", 1L, catUpdated, "1");
    CategorySeoResponse response =
        new CategorySeoResponse(
            "de_DE",
            "kleider",
            "damen",
            "Kleider online kaufen | krishlab",
            "Kleider",
            "Intro",
            "https://www.krishlab.de/de/kategorie/kleider",
            "Meta",
            true,
            JsonMapper.builder()
                .build()
                .readTree("{\"@context\":\"https://schema.org/\",\"@graph\":[]}"),
            List.of(
                new HreflangAlternate("de-DE", "https://www.krishlab.de/de/kategorie/kleider")));
    when(categorySeoService.findByLocaleAndCategoryId("de_DE", "kleider"))
        .thenReturn(new CategorySeoService.CategoryLookupResult(response, catETag, catUpdated));

    mockMvc
        .perform(get("/api/v1/seo/de_DE/categories/kleider"))
        .andExpect(status().isOk())
        .andExpect(header().string(HttpHeaders.ETAG, catETag))
        .andExpect(jsonPath("$.categoryId").value("kleider"))
        .andExpect(jsonPath("$.alternates[0].hreflang").value("de-DE"));

    mockMvc
        .perform(
            get("/api/v1/seo/de_DE/categories/kleider").header(HttpHeaders.IF_NONE_MATCH, catETag))
        .andExpect(status().isNotModified())
        .andExpect(content().string(""));
  }

  @Test
  void returns304WithValidatorsAndEmptyBodyOnMatchingETag() throws Exception {
    mockMvc
        .perform(
            get("/api/v1/seo/de_DE/products/945120")
                .header(HttpHeaders.IF_NONE_MATCH, expectedETag))
        .andExpect(status().isNotModified())
        .andExpect(header().string(HttpHeaders.ETAG, expectedETag))
        .andExpect(
            header()
                .string(
                    HttpHeaders.CACHE_CONTROL, "max-age=60, public, stale-while-revalidate=300"))
        .andExpect(header().exists(HttpHeaders.LAST_MODIFIED))
        .andExpect(content().string(""));

    mockMvc
        .perform(
            get("/api/v1/seo/de_DE/products/945120")
                .header(HttpHeaders.IF_NONE_MATCH, "W/" + expectedETag))
        .andExpect(status().isNotModified())
        .andExpect(content().string(""));
  }

  @Test
  void returns200OnMismatchedETag() throws Exception {
    mockMvc
        .perform(
            get("/api/v1/seo/de_DE/products/945120")
                .header(HttpHeaders.IF_NONE_MATCH, "\"stale-etag\""))
        .andExpect(status().isOk())
        .andExpect(header().string(HttpHeaders.ETAG, expectedETag))
        .andExpect(jsonPath("$.productId").value("945120"));
  }

  @Test
  void returns404WithoutEntityETagWhenMissing() throws Exception {
    when(repository.findById(new SeoPageId("de_DE", "missing"))).thenReturn(Optional.empty());

    mockMvc
        .perform(get("/api/v1/seo/de_DE/products/missing"))
        .andExpect(status().isNotFound())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(header().doesNotExist(HttpHeaders.ETAG))
        .andExpect(jsonPath("$.status").value(404));
  }
}
