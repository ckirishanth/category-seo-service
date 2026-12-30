package com.krishlab.categoryseo.config;

import io.swagger.v3.oas.annotations.enums.SecuritySchemeIn;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** OpenAPI 3 metadata configuration for CategorySEO REST endpoints. */
@Configuration
@SecurityScheme(
    name = OpenApiConfig.ADMIN_API_KEY_SCHEME,
    type = SecuritySchemeType.APIKEY,
    in = SecuritySchemeIn.HEADER,
    paramName = "X-Admin-Api-Key",
    description = "Administrative API key required for sitemap publishing endpoints.")
public class OpenApiConfig {

  public static final String ADMIN_API_KEY_SCHEME = "adminApiKey";

  @Bean
  public OpenAPI categorySeoOpenApi() {
    return new OpenAPI()
        .info(
            new Info()
                .title("CategorySEO API")
                .version("v1")
                .description(
                    "Asynchronous e-commerce SEO service: ingests product updates via Kafka, "
                        + "persists idempotent SEO metadata and Schema.org JSON-LD in PostgreSQL, "
                        + "serves conditional-GET storefront lookups, and publishes sharded gzipped "
                        + "XML sitemaps to S3.")
                .contact(new Contact().name("krishlab")));
  }

  /**
   * Documentation schema matching RFC 9457 {@link org.springframework.http.ProblemDetail} responses
   * produced by {@link GlobalExceptionHandler}.
   */
  @Schema(name = "ProblemDetail", description = "RFC 9457 error response")
  public record ProblemDetailSchema(
      @Schema(description = "Problem type URI", example = "about:blank") URI type,
      @Schema(description = "Short, human-readable summary", example = "Resource Not Found")
          String title,
      @Schema(description = "HTTP status code", example = "404") int status,
      @Schema(
              description = "Human-readable explanation",
              example = "SEO page not found for locale='de_DE', productId='945120'")
          String detail,
      @Schema(description = "URI identifying the occurrence") URI instance,
      @Schema(description = "Error timestamp (UTC)") Instant timestamp,
      @Schema(description = "Request path", example = "/api/v1/seo/de_DE/products/945120")
          String path,
      @Schema(description = "Optional validation field errors") List<Map<String, String>> errors) {

    public ProblemDetailSchema {
      errors = errors == null ? null : List.copyOf(errors);
    }
  }
}
