package com.krishlab.categoryseo.seo;

import java.time.Instant;

public record SitemapEntry(
    String productId, String canonicalUrl, Instant updatedAt, long lastEventVersion) {}
