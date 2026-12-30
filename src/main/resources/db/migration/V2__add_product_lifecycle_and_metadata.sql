ALTER TABLE seo_pages
    ADD COLUMN lifecycle_status VARCHAR(20) NOT NULL DEFAULT 'IN_STOCK',
    ADD COLUMN brand            VARCHAR(120),
    ADD COLUMN gtin             VARCHAR(32),
    ADD COLUMN mpn              VARCHAR(64),
    ADD COLUMN currency         VARCHAR(3)  NOT NULL DEFAULT 'EUR';

UPDATE seo_pages
SET lifecycle_status = CASE
    WHEN in_stock THEN 'IN_STOCK'
    ELSE 'OUT_OF_STOCK'
END;

ALTER TABLE seo_pages
    ADD CONSTRAINT chk_seo_pages_lifecycle_status
        CHECK (lifecycle_status IN ('IN_STOCK', 'OUT_OF_STOCK', 'DISCONTINUED'));

DROP INDEX IF EXISTS idx_seo_pages_sitemap_keyset;

CREATE INDEX idx_seo_pages_sitemap_keyset
    ON seo_pages (locale, product_id)
    WHERE lifecycle_status <> 'DISCONTINUED';

CREATE INDEX idx_seo_pages_product_locale
    ON seo_pages (product_id, locale)
    WHERE lifecycle_status <> 'DISCONTINUED';
