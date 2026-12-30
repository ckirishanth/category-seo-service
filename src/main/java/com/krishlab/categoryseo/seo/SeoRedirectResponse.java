package com.krishlab.categoryseo.seo;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

@Schema(
    description =
        "Flattened permanent redirect mapping from a superseded product slug to the current canonical URL")
public record SeoRedirectResponse(
    @Schema(description = "Market locale code", example = "de_DE") String locale,
    @Schema(description = "Superseded slug", example = "sommerkleid-v1-945120") String oldSlug,
    @Schema(description = "Current canonical slug", example = "sommerkleid-v3-945120")
        String newSlug,
    @Schema(description = "Product identifier / SKU", example = "945120") String productId,
    @Schema(
            description = "Target canonical URL",
            example = "https://www.krishlab.de/de/produkt/sommerkleid-v3-945120")
        String canonicalUrl,
    @Schema(
            description = "Recommended HTTP redirect status code for edge/storefront routing",
            example = "301")
        int statusCode,
    @Schema(description = "UTC timestamp when the redirect mapping was last updated")
        Instant updatedAt) {
  public static final int PERMANENT_REDIRECT_STATUS = 301;

  public static SeoRedirectResponse from(SeoRedirect redirect) {
    return new SeoRedirectResponse(
        redirect.getId().locale(),
        redirect.getId().oldSlug(),
        redirect.getNewSlug(),
        redirect.getProductId(),
        redirect.getCanonicalUrl(),
        PERMANENT_REDIRECT_STATUS,
        redirect.getUpdatedAt());
  }
}
