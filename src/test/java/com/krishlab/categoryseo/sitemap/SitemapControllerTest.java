package com.krishlab.categoryseo.sitemap;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.krishlab.categoryseo.config.GlobalExceptionHandler;
import com.krishlab.categoryseo.sitemap.SitemapPublisherService.PublishSummary;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class SitemapControllerTest {

  @Test
  void returns403ProblemDetailWhenAdminKeyNotConfigured() throws Exception {
    SitemapPublisherService service = mock(SitemapPublisherService.class);
    MockMvc mockMvc =
        MockMvcBuilders.standaloneSetup(new SitemapController(service, ""))
            .setControllerAdvice(new GlobalExceptionHandler())
            .build();

    mockMvc
        .perform(
            post("/api/v1/sitemaps/de_DE/publish")
                .header(SitemapController.ADMIN_API_KEY_HEADER, "anything"))
        .andExpect(status().isForbidden())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.status").value(403))
        .andExpect(jsonPath("$.title").value("Forbidden"))
        .andExpect(jsonPath("$.detail").value("Administrative access is not available."));

    verifyNoInteractions(service);
  }

  @Test
  void returns401ProblemDetailWhenHeaderMissingOrInvalid() throws Exception {
    SitemapPublisherService service = mock(SitemapPublisherService.class);
    MockMvc mockMvc =
        MockMvcBuilders.standaloneSetup(new SitemapController(service, "test-secret"))
            .setControllerAdvice(new GlobalExceptionHandler())
            .build();

    mockMvc
        .perform(post("/api/v1/sitemaps/de_DE/publish"))
        .andExpect(status().isUnauthorized())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.status").value(401))
        .andExpect(jsonPath("$.title").value("Unauthorized"))
        .andExpect(jsonPath("$.detail").value("Missing or invalid credentials."));

    mockMvc
        .perform(
            post("/api/v1/sitemaps/de_DE/publish")
                .header(SitemapController.ADMIN_API_KEY_HEADER, "wrong-key"))
        .andExpect(status().isUnauthorized())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.status").value(401));

    verifyNoInteractions(service);
  }

  @Test
  void publishesWhenAdminKeyMatches() throws Exception {
    SitemapPublisherService service = mock(SitemapPublisherService.class);
    when(service.publishForLocale("de_DE", false))
        .thenReturn(
            new PublishSummary(
                "de_DE",
                1,
                2,
                2,
                "sitemaps/de_DE/sitemap-index.xml",
                "sitemaps/de_DE/runs/20261221T220000Z",
                1,
                0,
                2,
                0,
                false,
                false));

    MockMvc mockMvc =
        MockMvcBuilders.standaloneSetup(new SitemapController(service, "test-secret"))
            .setControllerAdvice(new GlobalExceptionHandler())
            .build();

    mockMvc
        .perform(
            post("/api/v1/sitemaps/de_DE/publish")
                .header(SitemapController.ADMIN_API_KEY_HEADER, "test-secret"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.locale").value("de_DE"))
        .andExpect(jsonPath("$.urlsPublished").value(2));

    verify(service).publishForLocale("de_DE", false);
  }
}
