package com.krishlab.categoryseo.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** Propagates a UUID-based X-Correlation-Id across HTTP requests, responses, and SLF4J MDC. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class CorrelationIdFilter extends OncePerRequestFilter {

  public static final String HEADER_NAME = "X-Correlation-Id";
  public static final String MDC_KEY = "correlationId";
  private static final int MAX_CORRELATION_ID_LENGTH = 64;

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    String correlationId = resolveOrGenerate(request.getHeader(HEADER_NAME));
    MDC.put(MDC_KEY, correlationId);
    response.setHeader(HEADER_NAME, correlationId);
    try {
      filterChain.doFilter(request, response);
    } finally {
      MDC.remove(MDC_KEY);
    }
  }

  /**
   * Returns the trimmed supplied correlation ID if it is non-empty, at most 64 characters long, and
   * contains only printable ASCII characters ({@code 0x21..0x7E}, excluding
   * whitespace/control/CRLF); otherwise generates a new UUID.
   */
  public static String resolveOrGenerate(String raw) {
    if (raw != null) {
      String trimmed = raw.trim();
      if (!trimmed.isEmpty()
          && trimmed.length() <= MAX_CORRELATION_ID_LENGTH
          && isPrintableAscii(trimmed)) {
        return trimmed;
      }
    }

    return UUID.randomUUID().toString();
  }

  private static boolean isPrintableAscii(String value) {
    for (int i = 0; i < value.length(); i++) {
      char c = value.charAt(i);
      if (c < 0x21 || c > 0x7E) {
        return false;
      }
    }
    return true;
  }

  /**
   * Returns the current request's correlation ID from MDC, or generates one when no request context
   * is available.
   */
  public static String currentOrGenerate() {
    return resolveOrGenerate(MDC.get(MDC_KEY));
  }
}
