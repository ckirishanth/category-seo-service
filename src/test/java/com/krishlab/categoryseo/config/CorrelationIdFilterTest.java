package com.krishlab.categoryseo.config;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.FilterChain;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class CorrelationIdFilterTest {

  private final CorrelationIdFilter filter = new CorrelationIdFilter();

  @AfterEach
  void clearMdc() {
    MDC.clear();
  }

  @Test
  void echoesValidHeaderAndClearsMdcAfterRequest() throws Exception {
    MockHttpServletRequest request =
        new MockHttpServletRequest("GET", "/api/v1/seo/de_DE/products/1");
    request.addHeader(CorrelationIdFilter.HEADER_NAME, "trace-abc-123");
    MockHttpServletResponse response = new MockHttpServletResponse();
    AtomicReference<String> seenInChain = new AtomicReference<>();

    FilterChain chain = (req, res) -> seenInChain.set(MDC.get(CorrelationIdFilter.MDC_KEY));

    filter.doFilter(request, response, chain);

    assertThat(seenInChain.get()).isEqualTo("trace-abc-123");
    assertThat(response.getHeader(CorrelationIdFilter.HEADER_NAME)).isEqualTo("trace-abc-123");
    assertThat(MDC.get(CorrelationIdFilter.MDC_KEY)).isNull();
  }

  @Test
  void generatesUuidWhenHeaderMissingOrUnsafe() throws Exception {
    for (String invalid :
        new String[] {null, "   ", "bad\r\ninjected", "has space", "a".repeat(65)}) {
      MockHttpServletRequest request =
          new MockHttpServletRequest("POST", "/api/v1/catalog/products");
      if (invalid != null) {
        request.addHeader(CorrelationIdFilter.HEADER_NAME, invalid);
      }
      MockHttpServletResponse response = new MockHttpServletResponse();
      AtomicReference<String> seenInChain = new AtomicReference<>();

      filter.doFilter(
          request, response, (req, res) -> seenInChain.set(MDC.get(CorrelationIdFilter.MDC_KEY)));

      String generated = response.getHeader(CorrelationIdFilter.HEADER_NAME);
      assertThat(generated).isNotBlank().isEqualTo(seenInChain.get());
      assertThat(UUID.fromString(generated)).isNotNull();
      assertThat(MDC.get(CorrelationIdFilter.MDC_KEY)).isNull();
    }
  }

  @Test
  void clearsMdcEvenWhenDownstreamThrows() {
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/boom");
    request.addHeader(CorrelationIdFilter.HEADER_NAME, "req-err-1");
    MockHttpServletResponse response = new MockHttpServletResponse();

    try {
      filter.doFilter(
          request,
          response,
          (req, res) -> {
            throw new IllegalStateException("boom");
          });
    } catch (Exception _) {
      // expected
    }

    assertThat(MDC.get(CorrelationIdFilter.MDC_KEY)).isNull();
    assertThat(response.getHeader(CorrelationIdFilter.HEADER_NAME)).isEqualTo("req-err-1");
  }

  @Test
  void currentOrGenerateReusesActiveMdc() {
    MDC.put(CorrelationIdFilter.MDC_KEY, "existing-cid");
    assertThat(CorrelationIdFilter.currentOrGenerate()).isEqualTo("existing-cid");

    MDC.clear();
    assertThat(UUID.fromString(CorrelationIdFilter.currentOrGenerate())).isNotNull();
  }
}
