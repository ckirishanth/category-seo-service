# ADR-0003: Coordinate Per-Locale Sitemap Publishing with PostgreSQL Advisory Locks

- **Status:** Accepted
- **Date:** 2026-12-18

## Context
`SitemapPublisherService` scans dirty `seo_pages` rows per locale via keyset pagination, uploads gzipped XML shards (`sitemaps/{locale}/sitemap-products-{nnnn}.xml.gz`) and `sitemaps/{locale}/sitemap-index.xml` to S3, and resets the dirty flag. Running multiple application instances—or combining scheduled runs with manual `POST /api/v1/sitemaps/{locale}/publish` calls—risks overlapping exports for the same locale, wasted S3 writes, and clobbered shard/index files.

## Decision
Use **session-level PostgreSQL advisory locks** encapsulated in `SitemapPublishLock` (scoped per `locale`):
- Derive a deterministic 64-bit `bigint` lock key from the first 8 bytes of SHA-256 of `"categoryseo:sitemap-publish:" + locale` (avoiding 32-bit `String.hashCode()` collisions).
- Acquire the lock via `SELECT pg_try_advisory_lock(?)` (non-blocking) on a **dedicated JDBC `Connection`** borrowed from `DataSource` outside any JPA/Spring transaction, so database transactions are not held open during S3 network I/O.
- Release the lock via `SELECT pg_advisory_unlock(?)` on the **exact same `Connection`** in a `finally` block before returning the connection to HikariCP.
- On lock contention: skip quietly during scheduled runs and return `200 OK` with `skippedLocked: true` on manual `POST /api/v1/sitemaps/{locale}/publish` requests.

## Alternatives Considered
- **ShedLock (JDBC):** Adds an extra library dependency and a Flyway-managed lock table, though it provides declarative `@SchedulerLock`, DB-visible lock inspection, and `lockAtMostFor` expiry protection.
- **Redis / Redisson distributed lock:** Capable, but introduces a new infrastructure component solely for low-frequency sitemap coordination.
- **Database row lock (`SELECT ... FOR UPDATE`):** Keeps a database transaction open across slow S3 uploads, holding locks/MVCC snapshots longer than necessary.

## Consequences
- **Positive:** Zero new infrastructure or schema migrations; independent locks allow different locales (`de_DE`, `fr_FR`) to publish in parallel.
- **Positive:** If an instance crashes hard and drops its TCP connection, PostgreSQL releases the session-level lock automatically.
- **Trade-off:** Ties up one pooled JDBC connection per active publish job for the duration of the run; pool sizing must account for concurrent locales.
- **Trade-off:** Incompatible with transaction-level connection poolers (e.g., PgBouncer in transaction mode) and triggers session pinning on AWS RDS Proxy; requires direct connections or session-level pooling.
- **Trade-off:** No built-in TTL (`lockAtMostFor`) if a JVM freezes while keeping its TCP socket alive.