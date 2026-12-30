CREATE TABLE category_seo_pages (
    locale              VARCHAR(10)  NOT NULL,
    category_id         VARCHAR(64)  NOT NULL,
    parent_category_id  VARCHAR(64),
    title               VARCHAR(255) NOT NULL,
    h1                  VARCHAR(255) NOT NULL,
    intro_description   VARCHAR(500) NOT NULL,
    canonical_slug      VARCHAR(255) NOT NULL,
    canonical_url       VARCHAR(512) NOT NULL,
    meta_description    VARCHAR(160) NOT NULL,
    json_ld             JSONB        NOT NULL,
    active              BOOLEAN      NOT NULL DEFAULT TRUE,
    last_event_version  BIGINT       NOT NULL,
    last_event_id       UUID         NOT NULL,
    sitemap_dirty       BOOLEAN      NOT NULL DEFAULT TRUE,
    version             BIGINT       NOT NULL DEFAULT 0,
    updated_at          TIMESTAMPTZ  NOT NULL DEFAULT NOW(),

    CONSTRAINT pk_category_seo_pages PRIMARY KEY (locale, category_id),
    CONSTRAINT uq_category_seo_pages_locale_slug UNIQUE (locale, canonical_slug),
    CONSTRAINT chk_category_seo_pages_event_version CHECK (last_event_version > 0),
    CONSTRAINT chk_category_seo_pages_version CHECK (version >= 0)
);

CREATE INDEX idx_category_seo_pages_sitemap_keyset
    ON category_seo_pages (locale, category_id)
    WHERE active = TRUE;

CREATE INDEX idx_category_seo_pages_dirty
    ON category_seo_pages (locale, updated_at)
    WHERE sitemap_dirty = TRUE;

CREATE INDEX idx_category_seo_pages_category_locale
    ON category_seo_pages (category_id, locale)
    WHERE active = TRUE;
