# CategorySEO — Event-Driven E-Commerce SEO & Sitemap Service

An asynchronous backend service built with **Java 25** and **Spring Boot 4.2** that consumes product catalog updates
from **Apache Kafka**, maintains an idempotent SEO read model with Schema.org JSON-LD in **PostgreSQL**, serves
low-latency storefront lookups via REST (with conditional `ETag` caching), and exports sharded, gzipped XML sitemaps to
**Amazon S3** (**LocalStack** locally).

## Contents

- [Architecture](#architecture)
- [Tech Stack](#tech-stack)
- [Configuration Reference](#configuration-reference)
- [Local Development Setup](#local-development-setup)
- [End-to-End Smoke Test](#end-to-end-smoke-test)
- [Inspecting LocalStack S3 Sitemaps](#inspecting-localstack-s3-sitemaps)
- [Switching to Real AWS S3](#switching-to-real-aws-s3)
- [Terraform Infrastructure Guide](infra/terraform/README.md)
- [Troubleshooting](#troubleshooting)
- [Testing and Quality Gates](#testing-and-quality-gates)
- [Docker Container Build and Run](#docker-container-build-and-run)

---

## Architecture

```mermaid
flowchart TB
    subgraph Clients["Clients & Triggers"]
        SimClient["Catalog Producer<br/>(local profile)"]
        Storefront["Storefront / CDN"]
        Ops["Ops / Scheduler"]
    end

    subgraph App["categoryseo · Java 25 / Spring Boot 4.2"]
        CatCtrl["CatalogSimulationController<br/>POST /api/v1/catalog/products"]
        Producer["CatalogEventProducer<br/>key = productId · acks=all"]
        Consumer["SeoEventConsumer<br/>seo-indexer-group · concurrency=3"]
        Processor["ProductEventValidator<br/>& SeoGeneratorService"]
        DltHandler["@DltHandler<br/>(diagnostics & isolation)"]
        LookupCtrl["SeoLookupController<br/>products · redirects · categories"]
        CatSimCtrl["CategorySimulationController<br/>POST /api/v1/catalog/categories"]
        SitemapCtrl["SitemapController<br/>POST /api/v1/sitemaps/{locale}/publish"]
        SitemapSvc["SitemapPublisherService<br/>keyset pagination · gzip XML"]
        Lock["SitemapPublishLock<br/>pg_try_advisory_lock"]
        Repo["SeoPageRepository<br/>conditional UPSERT"]
    end

    subgraph Kafka["Apache Kafka 4.4 (KRaft)"]
        MainTopic["catalog.products.updated<br/>6 partitions · 7d retention"]
        RetryTopics["Retry Topics<br/>-retry-1000 / -retry-2000"]
        DltTopic["catalog.products.updated.dlt"]
    end

    subgraph Data["Persistence & Object Storage"]
        PG[("PostgreSQL 17<br/>seo_pages · seo_redirects · category_seo_pages")]
        S3[("S3 / LocalStack 4.0<br/>category-seo-sitemaps-local")]
    end

    SimClient -->|" POST event (202) "| CatCtrl
    CatCtrl --> Producer
    Producer -->|" ProductUpdatedEvent + X-Correlation-Id "| MainTopic
    MainTopic --> Consumer
    Consumer --> Processor
    Processor --> Repo
    Repo -->|" eventVersion guard +<br/>mark dirty "| PG
    Consumer -.->|" transient failure "| RetryTopics
    RetryTopics -.->|" re-deliver "| Consumer
    RetryTopics -.->|" retries exhausted "| DltTopic
    Consumer -.->|" validation / poison pill "| DltTopic
    DltTopic --> DltHandler
    Storefront -->|" GET SEO & JSON-LD "| LookupCtrl
    LookupCtrl --> Repo
    Ops -->|" POST publish "| SitemapCtrl
    SitemapCtrl --> SitemapSvc
    SitemapSvc -.->|" lock per locale "| Lock
    Lock -.->|" dedicated JDBC conn "| PG
    SitemapSvc -->|" read dirty rows &<br/>optimistic reset "| Repo
    SitemapSvc -->|" runs/&lt;ts&gt;/sitemap-*.xml.gz<br/>& sitemap-index.xml "| S3
```

### End-to-End Data Flow

1. **Catalog Event Ingestion (`POST /api/v1/catalog/products` → Kafka)**
    - Active in the `local` profile via `CatalogSimulationController`. Publishes `ProductUpdatedEvent` records to
      `catalog.products.updated` (6 partitions).
    - Records are keyed by `productId` (`acks=all`, `enable.idempotence=true`) to preserve per-SKU ordering within a
      partition.
    - `X-Correlation-Id` is propagated via MDC (`[cid=...]`) across HTTP handling, async Kafka producer callbacks, and
      Kafka consumer threads.
2. **Asynchronous SEO & JSON-LD Generation (`SeoEventConsumer` → PostgreSQL)**
    - Consumers (`seo-indexer-group`, concurrency `3`, `ack-mode=record`) validate events via `ProductEventValidator`
      (supported locales: `de_DE`, `at_AT`, `ch_DE`, `fr_FR`, `nl_NL`) and compute German umlaut-safe slugs (`ä`→`ae`,
      `ö`→`oe`, `ü`→`ue`, `ß`→`ss`), canonical URLs, 160-char meta descriptions (`seo.brand-name`), and Schema.org
      `Product` JSON-LD payloads.
    - Persistence uses a **single-round-trip PostgreSQL conditional `UPSERT`**
      (`ON CONFLICT (locale, product_id) DO UPDATE ... WHERE seo_pages.last_event_version < EXCLUDED.last_event_version`)
      so out-of-order or replayed events do not overwrite newer state. Updated rows are marked `sitemap_dirty = true`.
3. **Retry & Dead Letter Isolation (`@RetryableTopic` → `.dlt`)**
    - Transient failures retry with exponential backoff (`1000ms`, `2.0x`) across `catalog.products.updated-retry-1000`
      and `catalog.products.updated-retry-2000`.
    - Validation errors (`IllegalArgumentException`, `DataIntegrityViolationException`) and `ErrorHandlingDeserializer`
      poison pills bypass retries and route to `catalog.products.updated.dlt`.
    - `DltAwareValueSerializer` passes raw `byte[]` poison pills without `__TypeId__: [B` headers,
      `DltSafeValueDeserializer` falls back to UTF-8 strings on `.dlt` topics, and `@DltHandler`
      (`ConsumerRecord<String, Object>`) logs structured diagnostics and increments `seo.catalog.events.dlt` without
      blocking the DLT consumer.
4. **Storefront SEO Lookup (`GET /api/v1/seo/{locale}/...`)**
    - `GET /api/v1/seo/{locale}/products/{productId}` serves pre-computed metadata, enriched `Product` JSON-LD
      (`brand`, `gtin`, `mpn`, `priceCurrency`, `availability`), reciprocal `hreflang` `alternates`, and conditional
      `ETag` (`If-None-Match`) caching. `DISCONTINUED` products return **`410 Gone`** (`ProblemDetail`); `OUT_OF_STOCK`
      returns `200 OK` with `indexable: false` by default (`seo.sitemap.include-out-of-stock: false`).
    - `GET /api/v1/seo/{locale}/redirects/{slug}` returns flattened permanent redirect mappings (`statusCode: 301`)
      recorded automatically in `seo_redirects` whenever a newer `eventVersion` changes a product's slug (chains are
      flattened directly to the newest slug; reverting to an earlier slug removes the self-redirect).
    - `GET /api/v1/seo/{locale}/categories/{categoryId}` serves category SEO pages (seeded locally via
      `POST /api/v1/catalog/categories`) with canonical URLs stripped of facet/filter query parameters,
      `BreadcrumbList` + `ItemList` JSON-LD (no `Product` schema), `ETag` caching, and `hreflang` alternates.
    - Missing records throw `SeoPageNotFoundException` / `SeoRedirectNotFoundException` / `CategorySeoNotFoundException`
      (`404 Not Found`), handled globally by `GlobalExceptionHandler` using RFC 9457 `ProblemDetail`.
5. **Versioned Sharded Gzipped Sitemap Publishing (`POST /api/v1/sitemaps/{locale}/publish` → S3)**
    - Idle locales short-circuit when neither `seo_pages` nor `category_seo_pages` has dirty rows
      (`skippedNoChanges: true`) unless `?force=true` is passed.
    - Indexable product and category entries are streamed using **keyset pagination**, enforcing both
      `seo.sitemap.max-urls-per-shard` (`50000`) and `seo.sitemap.max-bytes-per-shard` (`52428800` uncompressed bytes).
    - Shards include `xmlns:xhtml="http://www.w3.org/1999/xhtml"` and reciprocal `<xhtml:link rel="alternate" .../>`
      elements for every indexable locale (excluding `DISCONTINUED` and non-indexable `OUT_OF_STOCK` locales).
    - All shards are uploaded under a run-scoped prefix (`sitemaps/{locale}/runs/{yyyyMMddTHHmmssZ}/sitemap-products-0001.xml.gz`,
      `sitemap-categories-0001.xml.gz`) **before** overwriting `sitemaps/{locale}/sitemap-index.xml`.
    - `sitemap_dirty` is cleared optimistically for exported rows (version-guarded) as well as omitted
      discontinued/out-of-stock/inactive rows older than the export start timestamp.
    - Optional cron publishing is controlled by `seo.sitemap.scheduling-enabled` (`false` in `local` and `prod` by default)
      and `seo.sitemap.cron` (`0 */15 * * * *`).

### Key Architectural Decisions

| Concern                     | Implementation                                                                          | Rationale                                                                                       |
|:----------------------------|:----------------------------------------------------------------------------------------|:------------------------------------------------------------------------------------------------|
| **Per-Product Ordering**    | Kafka partition key = `productId`                                                       | Sequential processing of rapid price/stock updates for the same SKU without global locking.     |
| **Idempotent Writes**       | Conditional `UPSERT` on `eventVersion`                                                  | Protects PostgreSQL state against out-of-order deliveries and at-least-once redeliveries.       |
| **Poison-Pill Safety**      | `DltAwareValueSerializer` + `DltSafeValueDeserializer` + `ConsumerRecord` `@DltHandler` | Prevents infinite retry loops and deserialization crashes on malformed JSON payloads in `.dlt`. |
| **Scalable Sitemap Export** | Keyset pagination + gzipped XML shards + version-guarded dirty reset                    | Avoids deep `OFFSET` scans and holds no DB transaction open during S3 I/O.                      |
| **Standardized Errors**     | `@RestControllerAdvice` returning RFC 9457 `ProblemDetail`                              | Consistent `400`, `404`, `410`, `502`, and `503` responses with `timestamp`, `path`, and validation `errors`. |
| **Local Cloud Parity**      | Configurable `seo.s3.endpoint` & `path-style-access`                                    | Runs against LocalStack locally and switches to real AWS S3 via environment variables only.     |

---

## Tech Stack

| Layer                     | Technology                                                                                                           |
|:--------------------------|:---------------------------------------------------------------------------------------------------------------------|
| **Language & Build**      | Java 25 (Temurin), Maven Wrapper `3.3.4` (Maven `3.10.2`)                                                            |
| **Framework**             | Spring Boot `4.2.1` (WebMVC, Kafka, Data JPA, Validation, Actuator; excludes `netty-nio-client` & `tomcat-embed-websocket`) |
| **Messaging**             | Apache Kafka `4.4.0` (KRaft), Spring Kafka `4.2.1`, Jackson `3.1.10` / `2.21.10` (explicit BOM overrides)            |
| **Database & Migrations** | PostgreSQL `17`, Hibernate `7.4`, Flyway `12.11`                                                                     |
| **Object Storage**        | AWS SDK for Java v2 `2.60.0` (`S3Client`), LocalStack `4.0` (S3)                                                     |
| **Testing & Quality**     | JUnit `6.1`, Mockito `5.24`, Testcontainers `2.0.5` (`@ServiceConnection`), JaCoCo `0.8.14` (`>= 80%` line coverage) |

---

## Configuration Reference

| Prefix        | Key Properties                                                      | Local Default                                                                  | Prod / AWS Override                                                                 |
|:--------------|:--------------------------------------------------------------------|:-------------------------------------------------------------------------------|:------------------------------------------------------------------------------------|
| `seo`         | `base-url`, `brand-name`                                            | `https://www.krishlab.de`, `krishlab`                                          | Inherited from `application.yaml`                                                   |
| `seo.s3`      | `endpoint`, `region`, `sitemap-bucket`, `path-style-access`         | `http://localhost:4566`, `eu-central-1`, `category-seo-sitemaps-local`, `true` | `SEO_S3_ENDPOINT=""`, `AWS_REGION`, `SITEMAP_S3_BUCKET`, `path-style-access: false` |
| `seo.sitemap` | `max-urls-per-shard`, `max-bytes-per-shard`, `include-out-of-stock`, `cron`, `scheduling-enabled`, `public-base-url` | `50000`, `52428800`, `false`, `0 */15 * * * *`, `false`, `${seo.base-url}` | `scheduling-enabled: false`, `SEO_SITEMAP_PUBLIC_BASE_URL` (CloudFront origin) |
| `seo.admin`   | `api-key`                                                           | `local-dev-admin-key` (`local` only; blank fails closed with `403`)            | `ADMIN_API_KEY` (Secrets Manager)                                                   |
| `seo.kafka`   | `catalog-topic`, `partitions`, `replication-factor`, `retention-ms` | `catalog.products.updated`, `6`, `1`, `604800000`                              | `replication-factor: 3`                                                             |

---

## Local Development Setup

### Prerequisites

- **Java 25 JDK**
- **Docker** and **Docker Compose** (on Windows, use `docker.exe` if another `docker` directory shadows it on `PATH`)

### 1. Start Infrastructure Containers

Start PostgreSQL, Kafka (KRaft), Kafka UI, and LocalStack:

```bash
docker compose up -d
docker compose ps
```

| Service           | Container Name   | Host Port | Purpose / UI                                                    |
|:------------------|:-----------------|:----------|:----------------------------------------------------------------|
| **PostgreSQL**    | `seo-postgres`   | `5432`    | Read model (`seodb`) & Flyway migrations                        |
| **Kafka (KRaft)** | `seo-kafka`      | `9092`    | Broker for catalog, retry, and DLT topics                       |
| **Kafka UI**      | `seo-kafka-ui`   | `8888`    | Topic, message, and consumer group UI (`http://localhost:8888`) |
| **LocalStack**    | `seo-localstack` | `4566`    | S3 API (`category-seo-sitemaps-local` in `eu-central-1`)        |

On startup, LocalStack automatically runs [infra/localstack/init-s3.sh](infra/localstack/init-s3.sh) to create the
`category-seo-sitemaps-local` bucket. Confirm it exists:

```bash
docker exec seo-localstack awslocal s3 ls
```

### 2. Run the Application

**Linux / macOS / Git Bash:**

```bash
SPRING_PROFILES_ACTIVE=local ./mvnw spring-boot:run
```

**Windows (PowerShell):**

```powershell
$env:SPRING_PROFILES_ACTIVE = "local"
.\mvnw.cmd spring-boot:run
```

Verify health, metrics, and API docs:

```bash
curl -s http://localhost:8080/actuator/health
curl -s http://localhost:8080/actuator/prometheus
```

- **Swagger UI (`local` profile):** `http://localhost:8080/swagger-ui.html`
- **OpenAPI JSON (`local` profile):** `http://localhost:8080/v3/api-docs` (disabled by default in `prod`)

### 3. Kafka Topics & Partition Layout

In **Kafka UI** (`http://localhost:8888`), **59 total partitions** appear when **Show Internal Topics** is enabled (9
application partitions when hidden):

| Topic                                 | Partitions | Notes                                                    |
|:--------------------------------------|:----------:|:---------------------------------------------------------|
| `__consumer_offsets` *(internal)*     |    `50`    | Default Kafka broker offset tracking topic               |
| `catalog.products.updated`            |    `6`     | Main catalog events topic (key = `productId`)            |
| `catalog.products.updated-retry-1000` |    `1`     | First non-blocking retry topic (`1000ms` backoff)        |
| `catalog.products.updated-retry-2000` |    `1`     | Second non-blocking retry topic (`2000ms` backoff)       |
| `catalog.products.updated.dlt`        |    `1`     | Dead Letter Topic for exhausted retries and poison pills |

To inspect topics via CLI (prefix with `MSYS_NO_PATHCONV=1` in Git Bash / UCRT64):

```bash
MSYS_NO_PATHCONV=1 docker exec seo-kafka /opt/kafka/bin/kafka-topics.sh \
  --bootstrap-server localhost:9092 --list
```

---

## End-to-End Smoke Test

1. **Publish a catalog update event:**

   **Linux / macOS:**
   ```bash
   curl -i -X POST http://localhost:8080/api/v1/catalog/products \
     -H "Content-Type: application/json; charset=utf-8" \
     -d '{
       "locale": "de_DE",
       "productId": "945120",
       "categoryId": "kleider",
       "title": "Sommerkleid mit Blütenmuster",
       "price": 39.99,
       "inStock": true,
       "eventVersion": 1
     }'
   ```

   > **Windows Git Bash / UCRT64 note:** Some shells encode pasted umlauts as Windows-1252 (`0xfc`), causing a
   `400 Bad Request`. Use JSON Unicode escapes (`"Sommerkleid mit Bl\u00fctenmuster"`), or in PowerShell send explicit
   UTF-8 bytes with `Invoke-RestMethod`.

   Expect `202 Accepted` with `"status": "ACCEPTED"` and an `X-Correlation-Id` response header matching `[cid=...]` in the
   application logs.

2. **Fetch pre-computed SEO metadata & JSON-LD (wait ~2 seconds for async consumption):**
   ```bash
   curl -i http://localhost:8080/api/v1/seo/de_DE/products/945120
   ```
   Test conditional `GET` using the returned `ETag` header (expect `304 Not Modified` with an empty body):
   ```bash
   curl -i -H 'If-None-Match: "<etag>"' http://localhost:8080/api/v1/seo/de_DE/products/945120
   ```

3. **Export gzipped sitemap shards & index to LocalStack S3:**
   ```bash
   curl -i -X POST http://localhost:8080/api/v1/sitemaps/de_DE/publish \
     -H "X-Admin-Api-Key: local-dev-admin-key"
   ```
   *(The `local` profile configures a dummy key `local-dev-admin-key`; production requires `ADMIN_API_KEY` from Secrets Manager and should block `/api/v1/sitemaps/*` on the public ALB.)*
   Running the same command again immediately without changes returns `"skippedNoChanges": true`. Append `?force=true`
   (or publish a higher `eventVersion`) to force a fresh upload.

---

## Inspecting LocalStack S3 Sitemaps

LocalStack does **not** serve a built-in web UI at `http://localhost:4566`. Use one of the three methods below to
inspect generated files:

### Option A — Browser (Path-Style URLs)

- **Bucket XML listing:** `http://localhost:4566/category-seo-sitemaps-local`
- **Sitemap index XML:** `http://localhost:4566/category-seo-sitemaps-local/sitemaps/de_DE/sitemap-index.xml`
- **Product / Category shard (`.xml.gz`):**
  `http://localhost:4566/category-seo-sitemaps-local/sitemaps/de_DE/runs/<yyyyMMddTHHmmssZ>/sitemap-products-0001.xml.gz`
  and `.../sitemap-categories-0001.xml.gz` (exact keys are listed in `sitemap-index.xml` and `runPrefix` in the publish response)

### Option B — CLI (`awslocal` inside `seo-localstack`)

These commands work directly in Bash, Git Bash / UCRT64, and PowerShell without path-conversion flags:

```bash
# List all buckets
docker exec seo-localstack awslocal s3 ls

# List all sitemap objects recursively
docker exec seo-localstack awslocal s3 ls s3://category-seo-sitemaps-local --recursive

# Print sitemap-index.xml
docker exec seo-localstack awslocal s3 cp \
  s3://category-seo-sitemaps-local/sitemaps/de_DE/sitemap-index.xml -

# Decompress and print a product shard XML from the latest run prefix
docker exec seo-localstack awslocal s3 cp \
  s3://category-seo-sitemaps-local/sitemaps/de_DE/runs/<yyyyMMddTHHmmssZ>/sitemap-products-0001.xml.gz - | gzip -dc
```

### Option C — LocalStack Resource Browser (Web UI)

1. Open [app.localstack.cloud](https://app.localstack.cloud) and sign in.
2. Confirm the instance points to `http://localhost:4566`.
3. Select region **`eu-central-1`**, then navigate to **S3 → `category-seo-sitemaps-local` → `sitemaps/de_DE/`**.

> **Ephemeral storage note:** LocalStack Community resets bucket contents whenever `seo-localstack` is recreated or
> restarted. If PostgreSQL still holds clean rows (`sitemap_dirty = false`) after a LocalStack restart, re-run
> `POST /api/v1/sitemaps/de_DE/publish?force=true` to repopulate the bucket.

---

## Switching to Real AWS S3

Because `S3Config` isolates LocalStack behind `seo.s3.endpoint`, you can keep PostgreSQL and Kafka running locally and
target a real AWS S3 bucket in `eu-central-1` with configuration only:

1. **Create a globally unique S3 bucket** in `eu-central-1` with **Block Public Access** enabled.
2. **Authenticate locally** without long-term static keys (e.g., `aws login` for IAM/console users, or
   `aws configure sso` + `aws sso login` for IAM Identity Center). Remove stale static credentials from
   `~/.aws/credentials` if they override your session profile.
3. **Grant least-privilege IAM permissions:**
    - `s3:PutObject`, `s3:GetObject` on `arn:aws:s3:::<bucket>/sitemaps/*`
    - `s3:ListBucket` on `arn:aws:s3:::<bucket>`
4. **Override S3 properties via environment variables** (leaving `SEO_S3_ENDPOINT` blank lets AWS SDK v2 use the default
   credential provider chain and virtual-hosted-style URLs):
   ```bash
   SEO_S3_ENDPOINT="" \
   SEO_S3_REGION=eu-central-1 \
   SEO_S3_SITEMAP_BUCKET=<your-globally-unique-bucket> \
   SEO_S3_PATH_STYLE_ACCESS=false \
   SPRING_PROFILES_ACTIVE=local \
   ./mvnw spring-boot:run
   ```

---

## Troubleshooting

| Symptom / Error                                                                    | Likely Cause                                                                                | Fix                                                                                                                                                                                                                                                  |
|:-----------------------------------------------------------------------------------|:--------------------------------------------------------------------------------------------|:-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `bind: An attempt was made to access a socket in a way forbidden` on `5432`/`4566` | Windows / Hyper-V dynamic TCP port exclusion overlaps `5432` or `4566`                      | Inspect with `netsh interface ipv4 show excludedportrange protocol=tcp`. Run `net stop winnat && net start winnat` in Admin PowerShell, or remap host ports (e.g. `15432:5432`, `14566:4566`) in `docker-compose.yaml` and `application-local.yaml`. |
| `stat C:/Program Files/Git/opt/kafka/bin/kafka-topics.sh: no such file`            | Git Bash (MSYS2/UCRT64) rewrote leading `/` container paths to Windows paths                | Prefix the command with `MSYS_NO_PATHCONV=1`, double the leading slash (`//opt/...`), or run it in PowerShell.                                                                                                                                       |
| `400 Bad Request` (`Invalid UTF-8 start byte 0xfc`)                                | Windows-1252/Latin-1 encoded umlaut (`ü`) sent from shell instead of UTF-8                  | Use JSON escapes (`\u00fc`), send a UTF-8 file with `--data-binary @payload.json`, or pass UTF-8 bytes in PowerShell.                                                                                                                                |
| `No type information in headers and no default type provided` in `.dlt`            | Message produced without Spring's `__TypeId__` header on an older config                    | Ensure `spring.json.value.default.type` is set to `com.krishlab.categoryseo.catalog.ProductUpdatedEvent` with `spring.json.use.type.headers: false` under `spring.kafka.consumer.properties`.                                                          |
| `category-seo-sitemaps-local` bucket is empty after restart                        | LocalStack Community storage is ephemeral by default                                        | Re-trigger `POST /api/v1/sitemaps/de_DE/publish?force=true` or publish a higher `eventVersion`.                                                                                                                                                      |
| `NoSuchBucket` in LocalStack                                                       | `init-s3.sh` did not complete on container startup                                          | Check `docker logs seo-localstack`, or create it manually: `docker exec seo-localstack awslocal s3 mb s3://category-seo-sitemaps-local --region eu-central-1`.                                                                                       |

---

## Testing and Quality Gates

The test suite uses **Testcontainers (`@ServiceConnection`)** to spin up isolated PostgreSQL 17, Apache Kafka 4.4, and
LocalStack S3 instances automatically—no running `docker compose` stack is required.

**Linux / macOS:**

```bash
./mvnw clean verify
```

**Windows (PowerShell):**

```powershell
.\mvnw.cmd clean verify
```

- Runs fast unit tests (`*Test`) and full-stack Testcontainers integration tests (`*IntegrationTest`).
- Enforces a minimum **80% line coverage** gate via **JaCoCo** (`target/site/jacoco/index.html`).

### CI / Quality Gates

The GitHub Actions workflow in [.github/workflows/ci.yaml](.github/workflows/ci.yaml) runs on pushes and pull requests
targeting `main` (and via manual `workflow_dispatch`):

- Checks out full Git history (`fetch-depth: 0`), installs Temurin JDK 25 with Maven caching, verifies Docker
  availability for Testcontainers, and runs `./mvnw -B --no-transfer-progress clean verify`.
- Uploads `target/site/jacoco/` as `jacoco-coverage-report` (14-day retention) when generated, and
  `target/surefire-reports/` as `test-reports` on failure.
- **Optional SonarQube Cloud analysis** runs automatically once all three repository settings are configured (skipped
  otherwise and on forked pull requests):
    - **Secret:** `SONAR_TOKEN`
    - **Variables:** `SONAR_ORGANIZATION` and `SONAR_PROJECT_KEY`
- **Parallel `docker-build-and-scan` job** runs independently alongside Maven (no `needs:` dependency), using GitHub
  Actions Buildx caching (`scope=categoryseo-docker`). On pull requests it runs only when Docker-relevant files change
  (`Dockerfile`, `.dockerignore`, `.trivyignore`, `pom.xml`, `mvnw`, `.mvn/**`, `src/main/**`, or
  `.github/workflows/ci.yaml`), while running unconditionally on `push` to `main` and `workflow_dispatch`.
- **Trivy security scanning** checks `Dockerfile` misconfigurations and scans the built image for **fixable** `CRITICAL`
  and `HIGH` OS/library vulnerabilities (`ignore-unfixed: true`), uploading `trivy-scan-report`
  (`trivy-image-results.json`, 14-day retention).
    - Add reviewed temporary exceptions to `.trivyignore` with an expiration comment (e.g.
      `CVE-YYYY-NNNN exp:YYYY-MM-DD`).
    - Set repository variable `ENABLE_SARIF_UPLOAD=true` to also upload SARIF findings to the GitHub Security tab
      (skipped on forked PRs).

---

## Docker Container Build and Run

The multi-stage [Dockerfile](Dockerfile) builds with `eclipse-temurin:25-jdk-noble`, extracts Spring Boot 4 layered JAR
artifacts (`-Djarmode=tools`), bundles the AWS RDS global CA certificate at `/etc/ssl/certs/aws-rds-global-bundle.pem`
for PostgreSQL `sslmode=verify-full`, and runs on `eclipse-temurin:25-jre-noble` as non-root UID/GID `10001:10001` with
graceful shutdown (`stop_grace_period: 65s` in Compose, `stopTimeout: 90` in ECS) and a port `8081`
`/actuator/health/readiness` `HEALTHCHECK`.

```bash
# Build the production image
docker build -t categoryseo:local .

# Optionally run the full stack including the hardened app container (read-only rootfs, MANAGEMENT_SERVER_PORT=8081)
docker compose --profile app up -d --build
```

Default `docker compose up -d` starts infrastructure containers only to avoid port `8080` conflicts during host/IDE
runs. In production, `MANAGEMENT_SERVER_PORT` is `8081` to isolate Actuator probes on an internal port.

### Deferred / Next Steps
- **Remote Terraform state & account guard (`F9`):** Bootstrap S3 state bucket, uncomment `backend "s3"` and `allowed_account_ids`, and refresh `aws/prod/.terraform.lock.hcl` with `linux_amd64` checksums.
- **App-level cloud observability (`F15`):** Add ADOT/AMP Prometheus scraping or CloudWatch log metric filters plus DLT, MSK consumer lag/disk, RDS connection/memory, and ECS memory alarms.
- **Connection pooling / advisory-lock scaling (`F18`):** `SitemapPublishLock` requires direct connections or session-level pooling (incompatible with transaction-mode PgBouncer and causes session pinning on AWS RDS Proxy).
- **Production category ingestion (`F19`):** `category_seo_pages` currently has only the local `CategorySimulationController`; a Kafka category consumer is not implemented yet.
- **Cross-locale dirty-flag propagation (known trade-off):** `upsertIfNewer` marks `sitemap_dirty = true` only for the incoming `(locale, product_id)`, not sibling locales. Quiet locales pick up cross-locale `hreflang` changes on unrelated dirty churn or via manual `?force=true` republish; automatic propagation (e.g., `sitemap_dirty_version` with `ORDER BY locale` lock ordering) is deferred as a future enhancement.