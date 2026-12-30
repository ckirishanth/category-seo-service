package com.krishlab.categoryseo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.krishlab.categoryseo.category.CategorySeoPageRepository;
import com.krishlab.categoryseo.config.CorrelationIdFilter;
import com.krishlab.categoryseo.config.SeoMetrics;
import com.krishlab.categoryseo.seo.SeoPageRepository;
import com.krishlab.categoryseo.seo.SeoRedirectRepository;
import io.micrometer.core.instrument.MeterRegistry;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

@Import(TestcontainersConfiguration.class)
@ActiveProfiles("local")
@SpringBootTest
class CatalogSeoPipelineIntegrationTest {

  @Autowired private WebApplicationContext webApplicationContext;

  @Autowired private SeoPageRepository repository;

  @Autowired private SeoRedirectRepository redirectRepository;

  @Autowired private CategorySeoPageRepository categoryRepository;

  @Autowired private KafkaTemplate<Object, Object> kafkaTemplate;

  @Autowired private MeterRegistry meterRegistry;

  @Autowired private CorrelationIdFilter correlationIdFilter;

  @Value("${seo.kafka.catalog-topic}")
  private String catalogTopic;

  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    mockMvc =
        MockMvcBuilders.webAppContextSetup(webApplicationContext)
            .addFilters(correlationIdFilter)
            .build();
    repository.deleteAllInBatch();
    redirectRepository.deleteAllInBatch();
    categoryRepository.deleteAllInBatch();
  }

  @Test
  void catalogPostConsumesEventPersistsAndServesSeoLookup() throws Exception {
    String requestBody =
        """
        {
          "locale": "de_DE",
          "productId": "945120",
          "categoryId": "kleider",
          "title": "Sommerkleid mit Blütenmuster",
          "price": 39.99,
          "inStock": true,
          "eventVersion": 1
        }
        """;

    String correlationId = "ci-trace-945120";
    double publishedBefore =
        meterRegistry
            .counter(SeoMetrics.CATALOG_EVENTS_PUBLISHED, "locale", "de_DE", "outcome", "success")
            .count();
    double upsertedBefore =
        meterRegistry
            .counter(SeoMetrics.CATALOG_EVENTS_CONSUMED, "locale", "de_DE", "outcome", "upserted")
            .count();

    MvcResult asyncResult =
        mockMvc
            .perform(
                post("/api/v1/catalog/products")
                    .header(CorrelationIdFilter.HEADER_NAME, correlationId)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(requestBody))
            .andExpect(request().asyncStarted())
            .andReturn();

    mockMvc
        .perform(asyncDispatch(asyncResult))
        .andExpect(status().isAccepted())
        .andExpect(jsonPath("$.status").value("ACCEPTED"))
        .andExpect(jsonPath("$.correlationId").value(correlationId))
        .andExpect(jsonPath("$.productId").value("945120"))
        .andExpect(result ->
            assertThat(result.getResponse().getHeader(CorrelationIdFilter.HEADER_NAME))
                .isEqualTo(correlationId));

    await()
        .atMost(Duration.ofSeconds(15))
        .pollInterval(Duration.ofMillis(200))
        .untilAsserted(() ->
            mockMvc
                .perform(get("/api/v1/seo/de_DE/products/945120"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.locale").value("de_DE"))
                .andExpect(jsonPath("$.productId").value("945120"))
                .andExpect(
                    jsonPath("$.canonicalUrl")
                        .value(
                            "https://www.krishlab.de/de/produkt/sommerkleid-mit-bluetenmuster-945120"))
                .andExpect(
                    jsonPath("$.metaDescription")
                        .value(
                            "Sommerkleid mit Blütenmuster in der Kategorie kleider – jetzt online entdecken bei krishlab."))
                .andExpect(jsonPath("$.inStock").value(true))
                .andExpect(jsonPath("$.jsonLd['@type']").value("Product"))
                .andExpect(
                    jsonPath("$.jsonLd.offers.availability").value("https://schema.org/InStock")));

    assertThat(
            meterRegistry
                .counter(
                    SeoMetrics.CATALOG_EVENTS_PUBLISHED, "locale", "de_DE", "outcome", "success")
                .count())
        .isEqualTo(publishedBefore + 1.0);
    assertThat(
            meterRegistry
                .counter(
                    SeoMetrics.CATALOG_EVENTS_CONSUMED, "locale", "de_DE", "outcome", "upserted")
                .count())
        .isEqualTo(upsertedBefore + 1.0);

    mockMvc
        .perform(get("/api/v1/seo/de_DE/products/does-not-exist"))
        .andExpect(status().isNotFound())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(headerDoesNotExist(HttpHeaders.ETAG))
        .andExpect(jsonPath("$.status").value(404))
        .andExpect(jsonPath("$.title").value("Resource Not Found"));
  }

  @Test
  void conditionalGetTransitions200To304AndInvalidatesOnNewEventVersion() throws Exception {
    String v1Body =
        """
        {
          "locale": "de_DE",
          "productId": "etag-945120",
          "categoryId": "kleider",
          "title": "Sommerkleid v1",
          "price": 39.99,
          "inStock": true,
          "eventVersion": 1
        }
        """;
    publishCatalogRequest(v1Body);

    await()
        .atMost(Duration.ofSeconds(15))
        .pollInterval(Duration.ofMillis(200))
        .untilAsserted(() ->
            mockMvc
                .perform(get("/api/v1/seo/de_DE/products/etag-945120"))
                .andExpect(status().isOk()));

    MvcResult v1Result =
        mockMvc
            .perform(get("/api/v1/seo/de_DE/products/etag-945120"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.jsonLd.offers.price").value("39.99"))
            .andReturn();
    String etagV1 = v1Result.getResponse().getHeader(HttpHeaders.ETAG);
    String cacheControlV1 = v1Result.getResponse().getHeader(HttpHeaders.CACHE_CONTROL);
    assertThat(etagV1).matches("^\"[0-9a-f]{32}\"$");
    assertThat(cacheControlV1).isEqualTo("max-age=60, public, stale-while-revalidate=300");

    MvcResult notModifiedResult =
        mockMvc
            .perform(
                get("/api/v1/seo/de_DE/products/etag-945120")
                    .header(HttpHeaders.IF_NONE_MATCH, etagV1))
            .andExpect(status().isNotModified())
            .andExpect(content().string(""))
            .andReturn();
    assertThat(notModifiedResult.getResponse().getHeader(HttpHeaders.ETAG)).isEqualTo(etagV1);
    assertThat(notModifiedResult.getResponse().getHeader(HttpHeaders.CACHE_CONTROL))
        .isEqualTo(cacheControlV1);

    String v2Body =
        """
        {
          "locale": "de_DE",
          "productId": "etag-945120",
          "categoryId": "kleider",
          "title": "Sommerkleid v2",
          "price": 49.99,
          "inStock": true,
          "eventVersion": 2
        }
        """;
    publishCatalogRequest(v2Body);

    await()
        .atMost(Duration.ofSeconds(15))
        .pollInterval(Duration.ofMillis(200))
        .untilAsserted(() -> {
          MvcResult v2Result =
              mockMvc
                  .perform(
                      get("/api/v1/seo/de_DE/products/etag-945120")
                          .header(HttpHeaders.IF_NONE_MATCH, etagV1))
                  .andExpect(status().isOk())
                  .andExpect(jsonPath("$.jsonLd.name").value("Sommerkleid v2"))
                  .andExpect(jsonPath("$.jsonLd.offers.price").value("49.99"))
                  .andReturn();
          String etagV2 = v2Result.getResponse().getHeader(HttpHeaders.ETAG);
          assertThat(etagV2).matches("^\"[0-9a-f]{32}\"$").isNotEqualTo(etagV1);
        });
  }

  @Test
  void openApiDocsExposeAllRoutesAndCachingHeaders() throws Exception {
    MvcResult result =
        mockMvc
            .perform(get("/v3/api-docs"))
            .andExpect(status().isOk())
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
            .andExpect(jsonPath("$.info.title").value("CategorySEO API"))
            .andExpect(jsonPath("$.paths['/api/v1/catalog/products'].post").exists())
            .andExpect(jsonPath("$.paths['/api/v1/catalog/categories'].post").exists())
            .andExpect(
                jsonPath("$.paths['/api/v1/seo/{locale}/products/{productId}'].get").exists())
            .andExpect(jsonPath("$.paths['/api/v1/seo/{locale}/redirects/{slug}'].get").exists())
            .andExpect(
                jsonPath("$.paths['/api/v1/seo/{locale}/categories/{categoryId}'].get").exists())
            .andExpect(jsonPath("$.paths['/api/v1/sitemaps/{locale}/publish'].post").exists())
            .andReturn();

    String json = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
    assertThat(json)
        .contains("If-None-Match")
        .contains("ETag")
        .contains("Cache-Control")
        .contains("\"410\"");
    assertThat(result.getResponse().getHeader(CorrelationIdFilter.HEADER_NAME)).isNotBlank();
  }

  private void publishCatalogRequest(String body) throws Exception {
    MvcResult asyncResult =
        mockMvc
            .perform(
                post("/api/v1/catalog/products")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(body))
            .andExpect(request().asyncStarted())
            .andReturn();
    mockMvc.perform(asyncDispatch(asyncResult)).andExpect(status().isAccepted());
  }

  private static org.springframework.test.web.servlet.ResultMatcher headerDoesNotExist(
      String name) {
    return result -> assertThat(result.getResponse().getHeader(name)).isNull();
  }

  @Test
  void validJsonWithoutTypeIdHeaderUpsertsInsteadOfRoutingToDlt() {
    String eventId = java.util.UUID.randomUUID().toString();
    String correlationId = java.util.UUID.randomUUID().toString();
    String rawJson =
        """
        {
          "eventId": "%s",
          "correlationId": "%s",
          "schemaVersion": 1,
          "locale": "de_DE",
          "productId": "no-type-header-100",
          "categoryId": "kleider",
          "title": "Kleid ohne Typ-Header",
          "price": 59.99,
          "inStock": true,
          "eventVersion": 1,
          "occurredAt": "2026-12-19T12:00:00Z"
        }
        """
            .formatted(eventId, correlationId);

    String dltTopic = catalogTopic + ".dlt";
    double dltBefore =
        meterRegistry.find(SeoMetrics.CATALOG_EVENTS_DLT).tag("topic", dltTopic).counters().stream()
            .mapToDouble(c -> c.count())
            .sum();

    ProducerRecord<Object, Object> headerlessRecord =
        new ProducerRecord<>(
            catalogTopic, null, "no-type-header-100", rawJson.getBytes(StandardCharsets.UTF_8));
    headerlessRecord
        .headers()
        .add(CorrelationIdFilter.HEADER_NAME, "no-type-cid-1".getBytes(StandardCharsets.UTF_8));
    kafkaTemplate.send(headerlessRecord);
    kafkaTemplate.flush();

    await()
        .atMost(Duration.ofSeconds(15))
        .pollInterval(Duration.ofMillis(200))
        .untilAsserted(() ->
            mockMvc
                .perform(get("/api/v1/seo/de_DE/products/no-type-header-100"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.productId").value("no-type-header-100"))
                .andExpect(
                    jsonPath("$.canonicalUrl")
                        .value(
                            "https://www.krishlab.de/de/produkt/kleid-ohne-typ-header-no-type-header-100"))
                .andExpect(jsonPath("$.jsonLd.offers.price").value("59.99")));

    double dltAfter =
        meterRegistry.find(SeoMetrics.CATALOG_EVENTS_DLT).tag("topic", dltTopic).counters().stream()
            .mapToDouble(c -> c.count())
            .sum();
    assertThat(dltAfter).isEqualTo(dltBefore);
  }

  @Test
  void slugChangesRecordAndFlattenRedirectChainsAndDeleteSelfRedirectOnRevert() throws Exception {
    publishCatalogRequest(
        """
        {
          "locale": "de_DE",
          "productId": "redir-100",
          "categoryId": "kleider",
          "title": "Kleid Alpha",
          "price": 39.99,
          "inStock": true,
          "eventVersion": 1,
          "brand": "krishlab",
          "gtin": "4006381333931",
          "mpn": "KL-100"
        }
        """);

    await()
        .atMost(Duration.ofSeconds(15))
        .pollInterval(Duration.ofMillis(200))
        .untilAsserted(() ->
            mockMvc
                .perform(get("/api/v1/seo/de_DE/products/redir-100"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.jsonLd.brand.name").value("krishlab"))
                .andExpect(jsonPath("$.jsonLd.gtin").value("4006381333931"))
                .andExpect(jsonPath("$.jsonLd.mpn").value("KL-100")));

    publishCatalogRequest(
        """
        {
          "locale": "de_DE",
          "productId": "redir-100",
          "categoryId": "kleider",
          "title": "Kleid Beta",
          "price": 42.99,
          "inStock": true,
          "eventVersion": 2
        }
        """);

    await()
        .atMost(Duration.ofSeconds(15))
        .pollInterval(Duration.ofMillis(200))
        .untilAsserted(() ->
            mockMvc
                .perform(get("/api/v1/seo/de_DE/redirects/kleid-alpha-redir-100"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.statusCode").value(301))
                .andExpect(jsonPath("$.newSlug").value("kleid-beta-redir-100")));

    publishCatalogRequest(
        """
        {
          "locale": "de_DE",
          "productId": "redir-100",
          "categoryId": "kleider",
          "title": "Kleid Gamma",
          "price": 45.99,
          "inStock": true,
          "eventVersion": 3
        }
        """);

    await()
        .atMost(Duration.ofSeconds(15))
        .pollInterval(Duration.ofMillis(200))
        .untilAsserted(() -> {
          mockMvc
              .perform(get("/api/v1/seo/de_DE/redirects/kleid-alpha-redir-100"))
              .andExpect(status().isOk())
              .andExpect(jsonPath("$.newSlug").value("kleid-gamma-redir-100"))
              .andExpect(
                  jsonPath("$.canonicalUrl")
                      .value("https://www.krishlab.de/de/produkt/kleid-gamma-redir-100"));
          mockMvc
              .perform(get("/api/v1/seo/de_DE/redirects/kleid-beta-redir-100"))
              .andExpect(status().isOk())
              .andExpect(jsonPath("$.newSlug").value("kleid-gamma-redir-100"));
        });

    // Revert title to v1 slug: self-redirect for kleid-alpha-redir-100 must be removed
    publishCatalogRequest(
        """
        {
          "locale": "de_DE",
          "productId": "redir-100",
          "categoryId": "kleider",
          "title": "Kleid Alpha",
          "price": 45.99,
          "inStock": true,
          "eventVersion": 4
        }
        """);

    await()
        .atMost(Duration.ofSeconds(15))
        .pollInterval(Duration.ofMillis(200))
        .untilAsserted(() -> {
          mockMvc
              .perform(get("/api/v1/seo/de_DE/redirects/kleid-alpha-redir-100"))
              .andExpect(status().isNotFound());
          mockMvc
              .perform(get("/api/v1/seo/de_DE/redirects/kleid-beta-redir-100"))
              .andExpect(status().isOk())
              .andExpect(jsonPath("$.newSlug").value("kleid-alpha-redir-100"));
          mockMvc
              .perform(get("/api/v1/seo/de_DE/redirects/kleid-gamma-redir-100"))
              .andExpect(status().isOk())
              .andExpect(jsonPath("$.newSlug").value("kleid-alpha-redir-100"));
        });
  }

  @Test
  void discontinuedProductReturns410AndIsExcludedFromAlternatesAndCategoryHasNoProductSchema()
      throws Exception {
    publishCatalogRequest(
        """
        {
          "locale": "de_DE",
          "productId": "multi-200",
          "categoryId": "kleider",
          "title": "Multi Locale Kleid",
          "price": 49.99,
          "inStock": true,
          "eventVersion": 1
        }
        """);
    publishCatalogRequest(
        """
        {
          "locale": "at_AT",
          "productId": "multi-200",
          "categoryId": "kleider",
          "title": "Multi Locale Kleid",
          "price": 49.99,
          "inStock": true,
          "eventVersion": 1
        }
        """);

    await()
        .atMost(Duration.ofSeconds(15))
        .pollInterval(Duration.ofMillis(200))
        .untilAsserted(() ->
            mockMvc
                .perform(get("/api/v1/seo/de_DE/products/multi-200"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.alternates.length()").value(2))
                .andExpect(jsonPath("$.alternates[0].hreflang").value("de-AT"))
                .andExpect(jsonPath("$.alternates[1].hreflang").value("de-DE")));

    // Discontinue at_AT locale -> 410 Gone and excluded from de_DE alternates
    publishCatalogRequest(
        """
        {
          "locale": "at_AT",
          "productId": "multi-200",
          "categoryId": "kleider",
          "title": "Multi Locale Kleid",
          "price": 49.99,
          "inStock": false,
          "lifecycleStatus": "DISCONTINUED",
          "eventVersion": 2
        }
        """);

    await()
        .atMost(Duration.ofSeconds(15))
        .pollInterval(Duration.ofMillis(200))
        .untilAsserted(() -> {
          mockMvc
              .perform(get("/api/v1/seo/at_AT/products/multi-200"))
              .andExpect(status().isGone())
              .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
              .andExpect(jsonPath("$.status").value(410));
          mockMvc
              .perform(get("/api/v1/seo/de_DE/products/multi-200"))
              .andExpect(status().isOk())
              .andExpect(jsonPath("$.alternates.length()").value(1))
              .andExpect(jsonPath("$.alternates[0].hreflang").value("de-DE"));
        });

    mockMvc
        .perform(
            post("/api/v1/catalog/categories")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {
                      "locale": "de_DE",
                      "categoryId": "kleider",
                      "parentCategoryId": "damen",
                      "name": "Kleider",
                      "rawSlugOrPath": "kleider?color=red&sort=price",
                      "active": true,
                      "eventVersion": 1
                    }
                    """))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("UPSERTED"))
        .andExpect(
            jsonPath("$.canonicalUrl").value("https://www.krishlab.de/de/kategorie/kleider"));

    MvcResult catResult =
        mockMvc
            .perform(get("/api/v1/seo/de_DE/categories/kleider"))
            .andExpect(status().isOk())
            .andExpect(
                jsonPath("$.canonicalUrl").value("https://www.krishlab.de/de/kategorie/kleider"))
            .andExpect(jsonPath("$.jsonLd['@graph'][0]['@type']").value("BreadcrumbList"))
            .andExpect(jsonPath("$.jsonLd['@graph'][1]['@type']").value("ItemList"))
            .andReturn();
    assertThat(catResult.getResponse().getContentAsString(StandardCharsets.UTF_8))
        .doesNotContain("\"@type\":\"Product\"");
  }

  @Test
  void malformedKafkaPayloadRoutesToDltWithCorrelationHeader() {
    String dltTopic = catalogTopic + ".dlt";
    double dltBefore =
        meterRegistry.find(SeoMetrics.CATALOG_EVENTS_DLT).tag("topic", dltTopic).counters().stream()
            .mapToDouble(c -> c.count())
            .sum();

    ProducerRecord<Object, Object> poisonRecord =
        new ProducerRecord<>(
            catalogTopic, null, "bad-sku", "{not-valid-json".getBytes(StandardCharsets.UTF_8));
    poisonRecord
        .headers()
        .add(CorrelationIdFilter.HEADER_NAME, "poison-cid-1".getBytes(StandardCharsets.UTF_8));
    kafkaTemplate.send(poisonRecord);
    kafkaTemplate.flush();

    await()
        .atMost(Duration.ofSeconds(15))
        .pollInterval(Duration.ofMillis(200))
        .untilAsserted(() -> {
          double dltAfter =
              meterRegistry
                  .find(SeoMetrics.CATALOG_EVENTS_DLT)
                  .tag("topic", dltTopic)
                  .counters()
                  .stream()
                  .mapToDouble(c -> c.count())
                  .sum();
          assertThat(dltAfter).isGreaterThan(dltBefore);
        });
  }
}
