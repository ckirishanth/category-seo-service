package com.krishlab.categoryseo.seo;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

/** Deterministic strong ETag generation and RFC 9110 weak comparison for {@code If-None-Match}. */
public final class ETagSupport {

  private static final int ETAG_BYTES = 16;

  private ETagSupport() {}

  /** Computes a quoted strong ETag from durable SEO row state and a template version token. */
  public static String computeStrongETag(
      String locale, String productId, long eventVersion, Instant updatedAt, String etagVersion) {
    String material =
        "%s|%s|%s|%d|%d"
            .formatted(
                etagVersion == null ? "1" : etagVersion,
                locale,
                productId,
                eventVersion,
                updatedAt != null ? updatedAt.toEpochMilli() : 0L);
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      byte[] hash = digest.digest(material.getBytes(StandardCharsets.UTF_8));
      return "\"" + HexFormat.of().formatHex(hash, 0, ETAG_BYTES) + "\"";
    } catch (NoSuchAlgorithmException ex) {
      throw new IllegalStateException("SHA-256 MessageDigest not available", ex);
    }
  }

  /**
   * Evaluates an {@code If-None-Match} header against the current entity tag using RFC 9110 weak
   * comparison (supports strong tags, weak {@code W/"..."} tags, lists, and {@code *}).
   */
  public static boolean matchesIfNoneMatch(String ifNoneMatchHeader, String currentETag) {
    if (ifNoneMatchHeader == null || ifNoneMatchHeader.isBlank()) {
      return false;
    }
    String currentOpaque = extractOpaqueTag(currentETag);
    if (currentOpaque == null) {
      return false;
    }
    for (String candidate : splitHeaderValues(ifNoneMatchHeader)) {
      if ("*".equals(candidate)) {
        return true;
      }
      String candidateOpaque = extractOpaqueTag(candidate);
      if (currentOpaque.equals(candidateOpaque)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Strips surrounding double quotes from a strong entity tag (for Spring's {@code
   * ResponseEntity.eTag}).
   */
  public static String unquote(String eTag) {
    if (eTag == null) {
      return null;
    }
    String trimmed = eTag.trim();
    if (trimmed.length() >= 2 && trimmed.startsWith("\"") && trimmed.endsWith("\"")) {
      return trimmed.substring(1, trimmed.length() - 1);
    }
    return trimmed;
  }

  private static String extractOpaqueTag(String rawTag) {
    if (rawTag == null) {
      return null;
    }
    String trimmed = rawTag.trim();
    if (trimmed.startsWith("W/")) {
      trimmed = trimmed.substring(2);
    }
    if (trimmed.length() >= 2 && trimmed.startsWith("\"") && trimmed.endsWith("\"")) {
      return trimmed.substring(1, trimmed.length() - 1);
    }
    return null;
  }

  private static List<String> splitHeaderValues(String header) {
    List<String> values = new ArrayList<>();
    StringBuilder current = new StringBuilder();
    boolean inQuotes = false;
    for (int i = 0; i < header.length(); i++) {
      char c = header.charAt(i);
      if (c == '"' && (i == 0 || header.charAt(i - 1) != '\\')) {
        inQuotes = !inQuotes;
        current.append(c);
      } else if (c == ',' && !inQuotes) {
        addIfNotBlank(values, current.toString());
        current.setLength(0);
      } else {
        current.append(c);
      }
    }
    addIfNotBlank(values, current.toString());
    return values;
  }

  private static void addIfNotBlank(List<String> values, String raw) {
    String trimmed = raw.trim();
    if (!trimmed.isEmpty()) {
      values.add(trimmed);
    }
  }
}
