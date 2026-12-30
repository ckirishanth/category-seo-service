CREATE TABLE seo_redirects (
    locale        VARCHAR(10)  NOT NULL,
    old_slug      VARCHAR(255) NOT NULL,
    new_slug      VARCHAR(255) NOT NULL,
    product_id    VARCHAR(64)  NOT NULL,
    canonical_url VARCHAR(512) NOT NULL,
    updated_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW(),

    CONSTRAINT pk_seo_redirects PRIMARY KEY (locale, old_slug),
    CONSTRAINT chk_seo_redirects_not_self CHECK (old_slug <> new_slug)
);

CREATE INDEX idx_seo_redirects_locale_product
    ON seo_redirects (locale, product_id);
