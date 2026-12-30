# ADR-0002: Guard `seo_pages` Writes with Conditional PostgreSQL UPSERTs

- **Status:** Accepted
- **Date:** 2026-12-18

## Context
Kafka provides at-least-once delivery by default. Consumer restarts, rebalances, manual DLT replays, or delayed `@RetryableTopic` deliveries (ADR-0001) can deliver duplicate or out-of-order `ProductUpdatedEvent` messages. Overwriting `seo_pages` blindly would regress prices, stock availability, canonical URLs, or JSON-LD back to stale values and trigger unnecessary sitemap exports.

## Decision
Implement writes in `SeoPageRepository` as a **single native conditional PostgreSQL `UPSERT`** (`INSERT ... ON CONFLICT ... DO UPDATE ... WHERE ...`) on `seo_pages`:
- Compare the incoming `eventVersion` against the stored version so only strictly newer events update the row (older or equal versions become a no-op).
- Mark updated or newly inserted rows dirty within the same atomic statement so the next sitemap export picks them up.
- Pair sitemap publishing with an **optimistic dirty-flag reset** so concurrent catalog updates arriving while an export is in flight remain flagged for the following run.
- Use the affected row count (`> 0` = applied, `0` = stale/duplicate ignored) to drive observability and logging rather than throwing errors on expected duplicates.

## Alternatives Considered
- **Read-then-write in JPA:** Adds an extra database round-trip and opens a race window unless wrapped in row locks or retry loops.
- **Unconditional `UPSERT`:** Simple, but vulnerable to stale overwrites during retries, rebalances, and event replays.
- **Separate deduplication table (by `eventId`):** Handles exact duplicates well, but does not prevent an *older* distinct event version from overwriting a newer one without additional version checks and cleanup jobs.

## Consequences
- **Positive:** Writes stay idempotent and safe against out-of-order delivery in a single atomic DB round-trip, keeping stale records out of sitemap churn.
- **Positive:** Works cleanly with `ack-mode=record` and safe DLT replay.
- **Trade-off:** Ties persistence logic to PostgreSQL's `ON CONFLICT ... WHERE` syntax rather than portable JPQL.
- **Trade-off:** Relies on upstream producers supplying a monotonically increasing `eventVersion` per `(locale, productId)`.