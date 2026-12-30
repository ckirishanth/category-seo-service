package com.krishlab.categoryseo.category;

import com.krishlab.categoryseo.category.CategorySeoService.CategoryUpdateRequest;
import com.krishlab.categoryseo.category.CategorySeoService.CategoryUpsertResult;
import com.krishlab.categoryseo.config.OpenApiConfig.ProblemDetailSchema;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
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
    description = "Local-only endpoints simulating inbound catalog events.")
public class CategorySimulationController {

  private final CategorySeoService categorySeoService;

  @PostMapping("/categories")
  @Operation(
      summary = "Upsert a simulated category SEO page",
      description =
          "Local-only endpoint applying conditional eventVersion UPSERT to category_seo_pages. "
              + "Strips facet/filter query parameters from canonical URLs and generates BreadcrumbList + ItemList JSON-LD.")
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "Category upserted or stale event ignored",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = CategoryUpsertResult.class))),
    @ApiResponse(
        responseCode = "400",
        description = "Invalid category update request",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                schema = @Schema(implementation = ProblemDetailSchema.class)))
  })
  public ResponseEntity<CategoryUpsertResult> upsertCategory(
      @Valid @RequestBody CategoryUpdateRequest request) {
    return ResponseEntity.ok(categorySeoService.upsert(request));
  }
}
