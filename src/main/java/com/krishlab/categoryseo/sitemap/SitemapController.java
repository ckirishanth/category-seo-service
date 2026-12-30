package com.krishlab.categoryseo.sitemap;

import com.krishlab.categoryseo.config.OpenApiConfig;
import com.krishlab.categoryseo.config.OpenApiConfig.ProblemDetailSchema;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/sitemaps")
@Tag(
    name = "Sitemaps",
    description = "Sharded gzipped XML sitemap generation and publishing to S3.")
public class SitemapController {

  public static final String ADMIN_API_KEY_HEADER = "X-Admin-Api-Key";

  private final SitemapPublisherService publisherService;
  private final String adminApiKey;

  public SitemapController(
      SitemapPublisherService publisherService,
      @Value("${seo.admin.api-key:}") String adminApiKey) {
    this.publisherService = publisherService;
    this.adminApiKey = adminApiKey;
  }

  @PostMapping("/{locale}/publish")
  @Operation(
      summary = "Publish XML sitemap shards and index for a locale",
      description =
          "Guarded per locale by a PostgreSQL advisory lock. Requires a valid X-Admin-Api-Key header; "
              + "fails closed with 403 when administrative access is not configured.",
      security = @SecurityRequirement(name = OpenApiConfig.ADMIN_API_KEY_SCHEME))
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description =
            "Publish summary (published, skipped due to no changes, or skipped due to lock)",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = SitemapPublisherService.PublishSummary.class))),
    @ApiResponse(
        responseCode = "400",
        description = "Unsupported locale",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                schema = @Schema(implementation = ProblemDetailSchema.class))),
    @ApiResponse(
        responseCode = "401",
        description = "Missing or invalid X-Admin-Api-Key",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                schema = @Schema(implementation = ProblemDetailSchema.class))),
    @ApiResponse(
        responseCode = "403",
        description = "Administrative endpoint is disabled because no key is configured",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                schema = @Schema(implementation = ProblemDetailSchema.class))),
    @ApiResponse(
        responseCode = "502",
        description = "Upstream S3 storage error",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                schema = @Schema(implementation = ProblemDetailSchema.class)))
  })
  public ResponseEntity<?> publishSitemap(
      @Parameter(description = "Supported market locale code", example = "de_DE", required = true)
          @PathVariable
          String locale,
      @Parameter(description = "Force rebuild even if no dirty rows exist", example = "false")
          @RequestParam(defaultValue = "false")
          boolean force,
      @RequestHeader(value = ADMIN_API_KEY_HEADER, required = false) String providedKey,
      HttpServletRequest request) {

    if (!StringUtils.hasText(adminApiKey)) {
      return errorResponse(
          HttpStatus.FORBIDDEN, "Forbidden", "Administrative access is not available.", request);
    }
    if (!StringUtils.hasText(providedKey)
        || !MessageDigest.isEqual(
            adminApiKey.getBytes(StandardCharsets.UTF_8),
            providedKey.getBytes(StandardCharsets.UTF_8))) {
      return errorResponse(
          HttpStatus.UNAUTHORIZED, "Unauthorized", "Missing or invalid credentials.", request);
    }

    return ResponseEntity.ok(publisherService.publishForLocale(locale, force));
  }

  private static ResponseEntity<ProblemDetail> errorResponse(
      HttpStatus status, String title, String detail, HttpServletRequest request) {
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
    problem.setTitle(title);
    problem.setProperty("timestamp", Instant.now());
    problem.setProperty("path", request.getRequestURI());
    return ResponseEntity.status(status)
        .contentType(MediaType.APPLICATION_PROBLEM_JSON)
        .body(problem);
  }
}
