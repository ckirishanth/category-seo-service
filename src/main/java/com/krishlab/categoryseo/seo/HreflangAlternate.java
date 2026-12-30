package com.krishlab.categoryseo.seo;

import io.swagger.v3.oas.annotations.media.Schema;

/** Reciprocal {@code hreflang} alternate link exposed in SEO API responses and XML sitemaps. */
@Schema(description = "Reciprocal hreflang alternate link for an indexable localized page")
public record HreflangAlternate(
    @Schema(description = "BCP 47 language-region tag", example = "de-DE") String hreflang,
    @Schema(
            description = "Canonical URL of the alternate page",
            example = "https://www.krishlab.de/de/produkt/sommerkleid-945120")
        String href) {}
