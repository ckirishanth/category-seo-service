CREATE TABLE seo_pages (
                           locale              VARCHAR(10)  NOT NULL,
                           product_id          VARCHAR(64)  NOT NULL,
                           category_id         VARCHAR(64)  NOT NULL,
                           canonical_slug      VARCHAR(255) NOT NULL,
                           canonical_url       VARCHAR(512) NOT NULL,
                           meta_description    VARCHAR(160) NOT NULL,
                           json_ld             JSONB        NOT NULL,
                           in_stock            BOOLEAN      NOT NULL DEFAULT TRUE,
                           last_event_version  BIGINT       NOT NULL,
                           last_event_id       UUID         NOT NULL,
                           sitemap_dirty       BOOLEAN      NOT NULL DEFAULT TRUE,
                           version             BIGINT       NOT NULL DEFAULT 0,
                           updated_at          TIMESTAMPTZ  NOT NULL DEFAULT NOW(),

                           CONSTRAINT pk_seo_pages PRIMARY KEY (locale, product_id),
                           CONSTRAINT uq_seo_pages_locale_slug UNIQUE (locale, canonical_slug),
                           CONSTRAINT chk_seo_pages_event_version CHECK (last_event_version > 0),
                           CONSTRAINT chk_seo_pages_version CHECK (version >= 0)
);

-- Category-level lookups and category SEO updates
CREATE INDEX idx_seo_pages_locale_category
    ON seo_pages (locale, category_id);

-- Keyset pagination for sitemap export
CREATE INDEX idx_seo_pages_sitemap_keyset
    ON seo_pages (locale, product_id)
    WHERE in_stock = TRUE;

-- Detect and retrieve pending sitemap changes by locale
CREATE INDEX idx_seo_pages_dirty
    ON seo_pages (locale, updated_at)
    WHERE sitemap_dirty = TRUE;