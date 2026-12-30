package com.krishlab.categoryseo.seo;

import com.krishlab.categoryseo.category.CategorySeoResponse;
import com.krishlab.categoryseo.category.CategorySeoService;
import com.krishlab.categoryseo.config.CorrelationIdFilter;
import com.krishlab.categoryseo.config.OpenApiConfig.ProblemDetailSchema;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/seo")
@RequiredArgsConstructor
@Tag(
    name = "SEO Lookup",
    description =
        "Storefront SEO metadata, redirects, category SEO, and JSON-LD lookup with conditional GET caching.")
public class SeoLookupController {

  private final SeoLookupService lookupService;
  private final CategorySeoService categorySeoService;

  @GetMapping("/{locale}/products/{productId}")
  @Operation(
      summary = "Fetch SEO metadata, hreflang alternates, and Product JSON-LD for a product",
      description =
          "Supports RFC 9110 conditional GET via If-None-Match and returns strong ETag, "
              + "Cache-Control, and Last-Modified headers. Returns 410 Gone for DISCONTINUED products.")
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "SEO metadata found",
        headers = {
          @Header(
              name = HttpHeaders.ETAG,
              description = "Strong entity tag",
              schema = @Schema(type = "string", example = "\"0123456789abcdef0123456789abcdef\"")),
          @Header(
              name = HttpHeaders.CACHE_CONTROL,
              description = "Public caching policy with stale-while-revalidate",
              schema =
                  @Schema(
                      type = "string",
                      example = "max-age=60, public, stale-while-revalidate=300")),
          @Header(
              name = HttpHeaders.LAST_MODIFIED,
              description = "Last update timestamp",
              schema = @Schema(type = "string")),
          @Header(
              name = CorrelationIdFilter.HEADER_NAME,
              description = "Propagated correlation ID",
              schema = @Schema(type = "string"))
        },
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = SeoPageResponse.class))),
    @ApiResponse(
        responseCode = "304",
        description = "Not Modified — client ETag matches current version (empty body)",
        headers = {
          @Header(
              name = HttpHeaders.ETAG,
              description = "Strong entity tag",
              schema = @Schema(type = "string")),
          @Header(
              name = HttpHeaders.CACHE_CONTROL,
              description = "Public caching policy",
              schema = @Schema(type = "string")),
          @Header(
              name = HttpHeaders.LAST_MODIFIED,
              description = "Last update timestamp",
              schema = @Schema(type = "string"))
        },
        content = @Content),
    @ApiResponse(
        responseCode = "400",
        description = "Invalid request",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                schema = @Schema(implementation = ProblemDetailSchema.class))),
    @ApiResponse(
        responseCode = "404",
        description = "SEO page not found",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                schema = @Schema(implementation = ProblemDetailSchema.class))),
    @ApiResponse(
        responseCode = "410",
        description = "Product has been permanently discontinued",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                schema = @Schema(implementation = ProblemDetailSchema.class)))
  })
  public ResponseEntity<SeoPageResponse> getProductSeo(
      @Parameter(description = "Market locale code", example = "de_DE", required = true)
          @PathVariable
          String locale,
      @Parameter(description = "Product identifier / SKU", example = "945120", required = true)
          @PathVariable
          String productId,
      @Parameter(
              in = ParameterIn.HEADER,
              name = HttpHeaders.IF_NONE_MATCH,
              description = "Optional entity tag(s) for conditional GET",
              example = "\"0123456789abcdef0123456789abcdef\"")
          @RequestHeader(value = HttpHeaders.IF_NONE_MATCH, required = false)
          String ifNoneMatch) {

    SeoLookupResult result = lookupService.findByLocaleAndProductId(locale, productId);
    return respondWithETag(result.body(), result.eTag(), result.lastModified(), ifNoneMatch);
  }

  @GetMapping("/{locale}/redirects/{slug}")
  @Operation(
      summary = "Resolve a permanent redirect target for a superseded product slug",
      description =
          "Returns 200 OK with the flattened redirect target metadata (statusCode=301) "
              + "for storefront/edge middleware, or 404 ProblemDetail when no redirect exists for the slug.")
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "Flattened redirect rule found",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = SeoRedirectResponse.class))),
    @ApiResponse(
        responseCode = "404",
        description = "No redirect mapping found for locale and slug",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                schema = @Schema(implementation = ProblemDetailSchema.class)))
  })
  public ResponseEntity<SeoRedirectResponse> getSlugRedirect(
      @Parameter(description = "Market locale code", example = "de_DE", required = true)
          @PathVariable
          String locale,
      @Parameter(
              description = "Old/superseded product slug",
              example = "sommerkleid-v1-945120",
              required = true)
          @PathVariable
          String slug) {
    return ResponseEntity.ok(lookupService.findRedirect(locale, slug));
  }

  @GetMapping("/{locale}/categories/{categoryId}")
  @Operation(
      summary =
          "Fetch SEO metadata, hreflang alternates, and BreadcrumbList/ItemList JSON-LD for a category",
      description =
          "Supports RFC 9110 conditional GET via If-None-Match. Category JSON-LD emits "
              + "BreadcrumbList and ItemList without Product schema.")
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "Category SEO metadata found",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = CategorySeoResponse.class))),
    @ApiResponse(
        responseCode = "304",
        description = "Not Modified — client ETag matches current version (empty body)",
        content = @Content),
    @ApiResponse(
        responseCode = "404",
        description = "Category SEO page not found",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                schema = @Schema(implementation = ProblemDetailSchema.class)))
  })
  public ResponseEntity<CategorySeoResponse> getCategorySeo(
      @Parameter(description = "Market locale code", example = "de_DE", required = true)
          @PathVariable
          String locale,
      @Parameter(description = "Category identifier", example = "kleider", required = true)
          @PathVariable
          String categoryId,
      @Parameter(
              in = ParameterIn.HEADER,
              name = HttpHeaders.IF_NONE_MATCH,
              description = "Optional entity tag(s) for conditional GET")
          @RequestHeader(value = HttpHeaders.IF_NONE_MATCH, required = false)
          String ifNoneMatch) {

    CategorySeoService.CategoryLookupResult result =
        categorySeoService.findByLocaleAndCategoryId(locale, categoryId);
    return respondWithETag(result.body(), result.eTag(), result.lastModified(), ifNoneMatch);
  }

  private <T> ResponseEntity<T> respondWithETag(
      T body, String strongETag, java.time.Instant lastModified, String ifNoneMatch) {
    String unquotedETag = ETagSupport.unquote(strongETag);
    CacheControl cacheControl = lookupService.cacheControl();

    if (ETagSupport.matchesIfNoneMatch(ifNoneMatch, strongETag)) {
      return ResponseEntity.status(HttpStatus.NOT_MODIFIED)
          .eTag(unquotedETag)
          .cacheControl(cacheControl)
          .lastModified(lastModified)
          .build();
    }

    return ResponseEntity.ok()
        .eTag(unquotedETag)
        .cacheControl(cacheControl)
        .lastModified(lastModified)
        .body(body);
  }
}
