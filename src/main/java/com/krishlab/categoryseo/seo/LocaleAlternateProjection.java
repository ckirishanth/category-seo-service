package com.krishlab.categoryseo.seo;

/** Projection row used for bulk cross-locale {@code hreflang} lookups without N+1 queries. */
public record LocaleAlternateProjection(String entityId, String locale, String canonicalUrl) {}
