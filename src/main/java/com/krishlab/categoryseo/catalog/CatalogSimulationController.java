package com.krishlab.categoryseo.catalog;

import com.krishlab.categoryseo.config.CorrelationIdFilter;
import com.krishlab.categoryseo.config.OpenApiConfig.ProblemDetailSchema;
import com.krishlab.categoryseo.seo.ProductLifecycleStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("local")
@RequiredArgsConstructor
@RequestMapping("/api/v1/catalog")
@Tag(
    name = "Catalog Simulation (Local)",
    description = "Local-only endpoint simulating inbound product catalog events to Kafka.")
public class CatalogSimulationController {

  private final CatalogEventProducer eventPublisher;

  @PostMapping("/products")
  @Operation(
      summary = "Publish a simulated product update event",
      description =
          "Local-only endpoint. Publishes a ProductUpdatedEvent to Kafka keyed by productId.")
  @Parameter(
      in = ParameterIn.HEADER,
      name = CorrelationIdFilter.HEADER_NAME,
      description = "Optional correlation ID (echoed in response and propagated via Kafka headers)")
  @ApiResponses({
    @ApiResponse(
        responseCode = "202",
        description = "Event accepted and queued to Kafka",
        headers =
            @Header(
                name = CorrelationIdFilter.HEADER_NAME,
                description = "Echoed correlation ID",
                schema = @Schema(type = "string")),
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = SimulateProductResponse.class))),
    @ApiResponse(
        responseCode = "400",
        description = "Request validation failed",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                schema = @Schema(implementation = ProblemDetailSchema.class))),
    @ApiResponse(
        responseCode = "502",
        description = "Upstream Kafka messaging failure",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                schema = @Schema(implementation = ProblemDetailSchema.class)))
  })
  public CompletableFuture<ResponseEntity<SimulateProductResponse>> simulateProductUpdate(
      @Valid @RequestBody SimulateProductRequest request) {

    var eventId = UUID.randomUUID();
    var correlationId = CorrelationIdFilter.currentOrGenerate();
    var eventCorrelationId = parseUuidOrGenerate(correlationId);

    ProductUpdatedEvent event =
        new ProductUpdatedEvent(
            eventId,
            eventCorrelationId,
            ProductUpdatedEvent.CURRENT_SCHEMA_VERSION,
            request.locale(),
            request.productId(),
            request.categoryId(),
            request.title(),
            request.price(),
            request.inStock(),
            request.eventVersion(),
            Instant.now(),
            request.lifecycleStatus(),
            request.brand(),
            request.gtin(),
            request.mpn(),
            request.currency());

    return eventPublisher
        .publish(event, correlationId)
        .thenApply(_ ->
            ResponseEntity.accepted()
                .body(
                    new SimulateProductResponse(
                        "ACCEPTED",
                        eventId.toString(),
                        correlationId,
                        request.productId(),
                        request.eventVersion())));
  }

  private static UUID parseUuidOrGenerate(String value) {
    try {
      return UUID.fromString(value);
    } catch (IllegalArgumentException _) {
      return UUID.randomUUID();
    }
  }

  @Schema(description = "Simulated inbound product catalog update")
  public record SimulateProductRequest(
      @Schema(description = "Supported market locale", example = "de_DE") @NotBlank String locale,
      @Schema(description = "Product identifier / SKU", example = "945120") @NotBlank
          String productId,
      @Schema(description = "Category identifier", example = "kleider") @NotBlank String categoryId,
      @Schema(description = "Product title", example = "Sommerkleid mit Blütenmuster") @NotBlank
          String title,
      @Schema(description = "Price in the target market currency", example = "39.99")
          @NotNull
          @DecimalMin("0.00")
          BigDecimal price,
      @Schema(
              description =
                  "Stock availability (backward-compatible; overridden when lifecycleStatus is provided)",
              example = "true")
          boolean inStock,
      @Schema(description = "Strictly increasing event version", example = "1") @Positive
          long eventVersion,
      @Schema(description = "Optional explicit lifecycle status", example = "IN_STOCK")
          ProductLifecycleStatus lifecycleStatus,
      @Schema(description = "Optional brand name for Product JSON-LD", example = "krishlab")
          String brand,
      @Schema(description = "Optional GTIN/EAN identifier", example = "4006381333931") String gtin,
      @Schema(description = "Optional Manufacturer Part Number", example = "KL-945120") String mpn,
      @Schema(
              description = "Optional ISO 4217 currency code (defaults to locale currency)",
              example = "EUR")
          String currency) {}

  @Schema(description = "Acknowledgement returned when a simulated catalog event is published")
  public record SimulateProductResponse(
      @Schema(description = "Ingestion status", example = "ACCEPTED") String status,
      @Schema(description = "Generated event UUID") String eventId,
      @Schema(description = "Propagated correlation ID") String correlationId,
      @Schema(description = "Product identifier / SKU", example = "945120") String productId,
      @Schema(description = "Accepted event version", example = "1") long eventVersion) {}
}
