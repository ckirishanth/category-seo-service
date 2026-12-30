package com.krishlab.categoryseo.config;

import com.krishlab.categoryseo.sitemap.SitemapPublisherService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/** Enables scheduled sitemap publishing when {@code seo.sitemap.scheduling-enabled=true}. */
@Slf4j
@Configuration
@EnableScheduling
@RequiredArgsConstructor
@ConditionalOnProperty(name = "seo.sitemap.scheduling-enabled", havingValue = "true")
public class SchedulingConfig {

  private final SitemapPublisherService sitemapPublisherService;

  @Scheduled(cron = "${seo.sitemap.cron}")
  public void publishDirtySitemaps() {
    log.info("Starting scheduled sitemap publish across supported locales");
    sitemapPublisherService.publishAllDirtyLocales();
  }
}
