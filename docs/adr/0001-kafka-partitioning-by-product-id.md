# ADR-0001: Partition `catalog.products.updated` by `productId`

- **Status:** Accepted
- **Date:** 2026-12-18

## Context
Catalog updates (price changes, stock status, title edits) arrive asynchronously on `catalog.products.updated` and drive pre-computed SEO metadata and Schema.org JSON-LD in PostgreSQL. We need concurrent consumer throughput without allowing rapid back-to-back updates for the same SKU to race unnecessarily across consumer threads.

## Decision
- Configure `catalog.products.updated` with **6 partitions** (replication factor `1` locally, `3` in production; 7-day retention / `604800000` ms) and broker `auto.create.topics.enable=false`.
- Publish `ProductUpdatedEvent` messages in `CatalogEventProducer` using **`productId` (SKU) as the Kafka record key**, with `acks=all` and `enable.idempotence=true`.
- Consume under `seo-indexer-group` with `concurrency=3` and record-level acknowledgment (`ack-mode=record`), assigning 2 partitions per thread locally and leaving headroom to scale up to 6 active consumers.
- Isolate failing messages using `@RetryableTopic` (3 attempts, exponential backoff) and `catalog.products.updated.dlt` rather than blocking a partition indefinitely.

## Alternatives Considered
- **Null key (round-robin):** Spreads load evenly, including hot SKUs, but lets concurrent consumers process consecutive updates for the same product simultaneously.
- **Composite key (`locale:productId`):** Allows parallel processing of different locales for the same product, at the cost of splitting per-product ordering across partitions. Kept simple with `productId` because product-level updates remain co-located.
- **Single partition:** Preserves global ordering, but caps consumer parallelism at one thread and creates a throughput bottleneck.

## Consequences
- **Positive:** Normal-path updates for a given `productId` arrive in order on a single partition while throughput scales across up to 6 consumers.
- **Trade-off (Hot Keys):** Heavy burst updates on a small set of SKUs concentrate on fewer partitions.
- **Trade-off (Retry Reordering):** Non-blocking `@RetryableTopic` topics mean a newer update on the main topic can overtake an older failing event waiting in a retry topic; consumer writes therefore rely on the conditional `eventVersion` guard (see [ADR-0002](0002-conditional-postgres-upsert.md)).