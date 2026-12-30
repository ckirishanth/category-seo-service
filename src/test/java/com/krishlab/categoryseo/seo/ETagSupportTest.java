package com.krishlab.categoryseo.seo;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class ETagSupportTest {

  private static final Instant T1 = Instant.parse("2026-12-18T12:00:00Z");
  private static final Instant T2 = Instant.parse("2026-12-18T12:05:00Z");

  @Test
  void computesDeterministicSingleQuotedStrongETagSensitiveToChanges() {
    String e1 = ETagSupport.computeStrongETag("de_DE", "945120", 1L, T1, "1");
    String e1Repeat = ETagSupport.computeStrongETag("de_DE", "945120", 1L, T1, "1");
    String eVersionBump = ETagSupport.computeStrongETag("de_DE", "945120", 2L, T1, "1");
    String eTimeBump = ETagSupport.computeStrongETag("de_DE", "945120", 1L, T2, "1");
    String eTemplateBump = ETagSupport.computeStrongETag("de_DE", "945120", 1L, T1, "2");

    assertThat(e1).matches("^\"[0-9a-f]{32}\"$").isEqualTo(e1Repeat);
    assertThat(eVersionBump).isNotEqualTo(e1);
    assertThat(eTimeBump).isNotEqualTo(e1);
    assertThat(eTemplateBump).isNotEqualTo(e1);
    assertThat(ETagSupport.unquote(e1)).matches("^[0-9a-f]{32}$");
  }

  @Test
  void matchesIfNoneMatchFollowingRfc9110WeakComparison() {
    String current = ETagSupport.computeStrongETag("de_DE", "945120", 1L, T1, "1");
    String other = ETagSupport.computeStrongETag("de_DE", "945120", 2L, T1, "1");

    assertThat(ETagSupport.matchesIfNoneMatch(current, current)).isTrue();
    assertThat(ETagSupport.matchesIfNoneMatch("W/" + current, current)).isTrue();
    assertThat(ETagSupport.matchesIfNoneMatch(other + ", " + current, current)).isTrue();
    assertThat(ETagSupport.matchesIfNoneMatch("\"a,b\", W/" + current, current)).isTrue();
    assertThat(ETagSupport.matchesIfNoneMatch("*", current)).isTrue();

    assertThat(ETagSupport.matchesIfNoneMatch(other, current)).isFalse();
    assertThat(ETagSupport.matchesIfNoneMatch("", current)).isFalse();
    assertThat(ETagSupport.matchesIfNoneMatch("   ", current)).isFalse();
    assertThat(ETagSupport.matchesIfNoneMatch(null, current)).isFalse();
    assertThat(ETagSupport.matchesIfNoneMatch("unquoted-tag", current)).isFalse();
    assertThat(ETagSupport.matchesIfNoneMatch(current, "invalid")).isFalse();
  }
}
