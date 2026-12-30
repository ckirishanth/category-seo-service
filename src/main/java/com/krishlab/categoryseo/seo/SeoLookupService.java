package com.krishlab.categoryseo.seo;

import com.krishlab.categoryseo.sitemap.SitemapProperties;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.CacheControl;
import org.springframework.stereotype.Service;

/**
 * Loads persisted SEO pages, redirect mappings, and computes HTTP caching validators plus
 * reciprocal {@code hreflang} alternates.
 */
@Service
@RequiredArgsConstructor
@EnableConfigurationProperties({SeoLookupProperties.class, SitemapProperties.class})
public class SeoLookupService {

  private final SeoPageRepository repository;
  private final SeoRedirectRepository redirectRepository;
  private final SeoLookupProperties properties;
  private final SitemapProperties sitemapProperties;

  public SeoLookupResult findByLocaleAndProductId(String locale, String productId) {
    SeoPage page =
        repository
            .findById(new SeoPageId(locale, productId))
            .orElseThrow(() -> new SeoPageNotFoundException(locale, productId));

    if (page.getLifecycleStatus() == ProductLifecycleStatus.DISCONTINUED) {
      throw new ProductGoneException(locale, productId);
    }

    boolean includeOutOfStock = sitemapProperties.includeOutOfStock();
    List<HreflangAlternate> alternates =
        page.getLifecycleStatus().isIndexable(includeOutOfStock)
            ? repository.findIndexableAlternatesByProductId(productId, includeOutOfStock).stream()
                .map(row ->
                    new HreflangAlternate(
                        LocaleSupport.toHreflang(row.locale()), row.canonicalUrl()))
                .sorted(Comparator.comparing(HreflangAlternate::hreflang))
                .toList()
            : List.of();

    String eTag =
        ETagSupport.computeStrongETag(
            page.getId().locale(),
            page.getId().productId(),
            page.getLastEventVersion(),
            page.getUpdatedAt(),
            properties.etagVersion());
    Instant lastModified = page.getUpdatedAt().truncatedTo(ChronoUnit.SECONDS);
    return new SeoLookupResult(
        SeoPageResponse.from(page, includeOutOfStock, alternates), eTag, lastModified);
  }

  public SeoRedirectResponse findRedirect(String locale, String slug) {
    SeoRedirect redirect =
        redirectRepository
            .findById(new SeoRedirectId(locale, slug))
            .orElseThrow(() -> new SeoRedirectNotFoundException(locale, slug));
    return SeoRedirectResponse.from(redirect);
  }

  public CacheControl cacheControl() {
    return CacheControl.maxAge(properties.cacheMaxAge())
        .cachePublic()
        .staleWhileRevalidate(properties.staleWhileRevalidate());
  }
}
