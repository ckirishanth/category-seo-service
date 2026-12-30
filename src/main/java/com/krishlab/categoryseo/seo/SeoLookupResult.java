package com.krishlab.categoryseo.seo;

import java.time.Instant;

/**
 * Internal lookup wrapper carrying HTTP validator metadata without altering {@link
 * SeoPageResponse}.
 */
public record SeoLookupResult(SeoPageResponse body, String eTag, Instant lastModified) {}
