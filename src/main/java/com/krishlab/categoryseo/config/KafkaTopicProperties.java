package com.krishlab.categoryseo.config;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@ConfigurationProperties(prefix = "seo.kafka")
@Validated
public record KafkaTopicProperties(
    @NotBlank String catalogTopic,
    @Positive int partitions,
    @Positive short replicationFactor,
    @Positive long retentionMs) {}
