package com.krishlab.categoryseo.seo;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@ConfigurationProperties(prefix = "seo")
@Validated
public record SeoProperties(@NotBlank String baseUrl, @NotBlank String brandName) {}
