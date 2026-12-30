package com.krishlab.categoryseo.category;

import java.time.Instant;

public record CategorySitemapEntry(
    String categoryId, String canonicalUrl, Instant updatedAt, long lastEventVersion) {}
