package com.krishlab.categoryseo.category;

import com.krishlab.categoryseo.seo.HreflangAlternate;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import tools.jackson.databind.JsonNode;

@Schema(
    description =
        "Pre-computed SEO metadata and BreadcrumbList/ItemList JSON-LD for a category page")
public record CategorySeoResponse(
    @Schema(description = "Market locale code", example = "de_DE") String locale,
    @Schema(description = "Category identifier", example = "kleider") String categoryId,
    @Schema(description = "Optional parent category identifier", example = "damen")
        String parentCategoryId,
    @Schema(description = "HTML title tag", example = "Kleider online kaufen | krishlab")
        String title,
    @Schema(description = "Primary H1 heading", example = "Kleider") String h1,
    @Schema(description = "Short factual intro description for the category page")
        String introDescription,
    @Schema(
            description = "Canonical storefront URL (facet/filter parameters stripped)",
            example = "https://www.krishlab.de/de/kategorie/kleider")
        String canonicalUrl,
    @Schema(description = "SEO meta description (max 160 chars)") String metaDescription,
    @Schema(
            description = "Whether the category is active and included in sitemaps",
            example = "true")
        boolean active,
    @Schema(description = "Schema.org BreadcrumbList + ItemList JSON-LD @graph (no Product schema)")
        JsonNode jsonLd,
    @Schema(description = "Reciprocal hreflang alternates across active locales")
        List<HreflangAlternate> alternates) {

  public CategorySeoResponse {
    alternates = alternates == null ? List.of() : List.copyOf(alternates);
  }

  public static CategorySeoResponse from(CategorySeoPage page, List<HreflangAlternate> alternates) {
    return new CategorySeoResponse(
        page.getId().locale(),
        page.getId().categoryId(),
        page.getParentCategoryId(),
        page.getTitle(),
        page.getH1(),
        page.getIntroDescription(),
        page.getCanonicalUrl(),
        page.getMetaDescription(),
        page.isActive(),
        page.getJsonLd(),
        alternates);
  }
}
