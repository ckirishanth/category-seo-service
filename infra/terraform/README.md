# Terraform Infrastructure — CategorySEO

Beginner-friendly guide to the Terraform configurations in `infra/terraform/`, strictly grounded in the files currently in this repository.

> [!NOTE]
> Both `infra/terraform/local/` and `infra/terraform/aws/prod/` pass `terraform fmt -check -recursive` and `terraform validate` cleanly. Remote `backend "s3"` and prod SSM parameters remain **Reference / Next Step** items before deploying to a real AWS account.

---

## 1. Overview & Separation of Concerns

| Layer                                   | Owns                                                                                                     | Examples in This Repo                                                                                                                                      |
|:----------------------------------------|:---------------------------------------------------------------------------------------------------------|:-----------------------------------------------------------------------------------------------------------------------------------------------------------|
| **Spring YAML** (`src/main/resources/`) | Application defaults, bean wiring, serialization, logging format, placeholder mappings                   | `application.yaml`, `application-local.yaml`, `application-prod.yaml`                                                                                      |
| **Terraform** (`infra/terraform/`)      | Declarative cloud resource topology, IAM roles/policies, encryption, lifecycle rules, networking, alarms | `local/*.tf` (LocalStack S3 + SSM), `aws/prod/*.tf` (VPC, ALB, CloudFront, ECS, RDS, MSK, KMS, S3, IAM, monitoring)                                        |
| **AWS Runtime**                         | Live injected configuration, secrets, short-lived IAM credentials, managed data stores, edge caching     | ECS Task/Execution Roles, Secrets Manager, SSM Parameter Store *(local exists; prod SSM parameters are a Reference / Next Step)*, S3, RDS, MSK, CloudFront |

---

## 2. Architecture & Workflow Flow

```mermaid
flowchart TB
    subgraph Local["Local Development Workflow (docker-compose + LocalStack)"]
        DC["docker-compose.yaml<br/>Postgres 17 · Kafka 4.4 · LocalStack 4.0"]
        InitSh["infra/localstack/init-s3.sh<br/>creates category-seo-sitemaps-local"]
        LocalTF["Optional: infra/terraform/local/<br/>local state · dummy creds · :4566<br/>S3 + SSM (/seo/local/config/*)"]
        LocalApp["Spring Boot (local profile)<br/>application-local.yaml<br/>http://localhost:4566 · path-style=true"]
        DC --> InitSh --> LocalApp
        DC --> LocalTF --> LocalApp
    end

    subgraph Prod["AWS Prod Flow (Reference / Target Architecture)"]
        Bootstrap["One-Time Prerequisite<br/>Remote State S3 Bucket<br/>(versioned · encrypted · BPA)"]
        TFRun["terraform init / plan / apply<br/>infra/terraform/aws/prod/<br/>(backend 's3', use_lockfile = true)"]
        Resources["AWS Resources<br/>VPC · ALB · CloudFront (OAC) · S3<br/>ECS Fargate · RDS · MSK · KMS · Secrets"]
        Runtime["Injected Env Vars + Secrets<br/>+ ECS Task Role (S3 & MSK IAM)"]
        ProdApp["Spring Boot (prod profile)<br/>application-prod.yaml<br/>path-style=false · :8080 / :8081"]
        Bootstrap --> TFRun --> Resources --> Runtime --> ProdApp
    end
```

---

## 3. Directory Layout

There are currently **no** shared `modules/` or `envs/` subdirectories — the repo has two separate root configurations:

```text
infra/terraform/
├── README.md                  # This guide
├── local/                     # Validates cleanly; targets LocalStack on localhost:4566
│   ├── .terraform.lock.hcl    # Committed provider lockfile (hashicorp/aws ~> 6.0)
│   ├── locals.tf              # Bucket naming & common_tags (ManagedBy = "terraform")
│   ├── outputs.tf             # Exposes sitemap bucket name/ARN and SSM base-url path
│   ├── providers.tf           # LocalStack-only endpoints, dummy test creds, path-style S3
│   ├── s3.tf                  # Local sitemap bucket, versioning, BPA, SSE, DenyInsecureTransport, lifecycle, ownership
│   ├── ssm.tf                 # /seo/local/config/{base-url,sitemap-bucket} String parameters
│   ├── terraform.tfvars       # Local defaults (gitignore — do not commit real tfvars)
│   ├── variables.tf           # Local input variables
│   └── versions.tf            # Terraform >= 1.15.0, hashicorp/aws ~> 6.0 (local state)
└── aws/
    └── prod/                  # Validates cleanly; reference prod root (enable backend "s3" before apply)
        ├── .terraform.lock.hcl # Provider lockfile (windows_amd64; re-run providers lock for linux_amd64)
        ├── alb.tf             # Public ALB (with access_logs), TLS 1.3 HTTPS listener, TG health check (:8081)
        ├── cloudfront.tf      # CloudFront distribution + SigV4 OAC + custom short-TTL cache policy
        ├── database.tf        # RDS subnet group, monitoring role, Postgres Multi-AZ instance (prevent_destroy)
        ├── ecr.tf             # Private ECR repository (immutable tags, scan_on_push, AES256)
        ├── ecs.tf             # ECS cluster, CloudWatch log group, hardened Fargate task definition (readonlyRootFilesystem, drop ALL, /tmp volume, stopTimeout=90)
        ├── ecs-autoscaling.tf # Target-tracking CPU (60%) & memory (70%) autoscaling (min 2, max 6)
        ├── ecs-service.tf     # ECS service, rolling deploy circuit breaker, ignore_changes on desired_count
        ├── iam.tf             # Separate Execution Role (ECR/logs/Secrets) & Task Role (S3 /sitemaps/* & MSK IAM)
        ├── kms.tf             # Customer-managed KMS keys for RDS and Secrets Manager (prevent_destroy)
        ├── locals.tf          # common_tags and name_prefix
        ├── monitoring.tf      # CloudWatch alarms, SNS topic/email subscription, dashboard
        ├── msk.tf             # 3-broker MSK cluster + aws_msk_configuration (auto-create off, RF=3, min ISR=2), TLS, IAM SASL (iam = true)
        ├── networking.tf      # VPC, 3 AZs (public/app/data subnets), IGW, 3 NAT gateways, route tables
        ├── outputs.tf         # Exports VPC, ECR, IAM, S3, KMS, ECS, ALB, MSK, CloudFront, monitoring IDs
        ├── providers.tf       # AWS provider with default_tags (allowed_account_ids template ready)
        ├── s3.tf              # Private sitemap bucket (prevent_destroy), OAC policy, S3 Gateway endpoint, ALB logs bucket
        ├── secrets.tf         # Empty Secrets Manager containers (DB creds + ADMIN_API_KEY; populated outside Terraform)
        ├── security-group-rules.tf # Standalone aws_vpc_security_group_*_rule rules (ports 80, 443, 8080, 8081, 5432, 9098)
        ├── security-groups.tf # Standalone SG shells (alb, ecs, rds, msk, vpc_endpoints)
        ├── variables.tf       # Required & defaulted inputs (container_image, acm_certificate_arn, shop_base_url, etc.)
        ├── versions.tf        # Terraform >= 1.15.0, hashicorp/aws ~> 6.0 (TODO remote S3 backend)
        ├── vpc-endpoints.tf   # Interface endpoints (ecr.api, ecr.dkr, logs, secretsmanager)
        └── vpc-flow-logs.tf   # VPC Flow Logs to CloudWatch Logs (30-day retention)
```

### Remaining Reference / Next Steps Before Real AWS Apply
1. **Enable remote backend:** Uncomment the `backend "s3"` template in `aws/prod/versions.tf` pointing to a pre-existing versioned, encrypted, Block-Public-Access state bucket (see Step 2 below).
2. **Enable account guard:** Uncomment `allowed_account_ids` in `aws/prod/providers.tf` with your target production AWS account ID.
3. **Cross-platform lockfile:** Re-run `terraform -chdir=infra/terraform/aws/prod providers lock -platform=linux_amd64 -platform=windows_amd64` once `releases.hashicorp.com` is reachable (current lockfile only contains `windows_amd64`).
4. **S3 run-prefix cleanup:** `aws_s3_bucket_lifecycle_configuration.sitemaps` intentionally does **not** use a wildcard prefix (`sitemaps/*/runs/*` matches a literal `*` in S3 lifecycle XML, and age-based expiry can delete the active run of an idle locale). Use per-locale prefixes or object tagging + post-publish cleanup if expiring superseded shards.
5. **Scheduling strategy:** Both `application-prod.yaml` (`${SITEMAP_SCHEDULING_ENABLED:false}`) and `ecs.tf` (`"false"`) default scheduling to **`false`**. Either switch `SITEMAP_SCHEDULING_ENABLED` to `"true"` (coordinated across tasks by PostgreSQL `SitemapPublishLock`) or add an AWS **EventBridge Scheduler** *(not yet in Terraform)*.

---

## 4. End-to-End AWS Terraform Workflow (Step by Step)

### Step 1: Prerequisites
- **Terraform `>= 1.15.0`** (repo tested with `v1.17.3`; `use_lockfile = true` requires `>= 1.10.0`).
- **AWS CLI v2** authenticated with short-lived credentials — **no static IAM access keys**:
  ```bash
  aws configure sso
  aws sso login --profile <your-prod-profile>
  export AWS_PROFILE=<your-prod-profile>
  aws sts get-caller-identity
  ```
  *(Alternatively use `aws login` for console/IAM users if enabled in your org.)*

### Step 2: One-Time Remote State Bucket Bootstrap *(Reference / Next Step)*
Do **not** create the Terraform state bucket inside the same root that stores its state in that bucket. Create it once beforehand (via AWS Console, CLI, or a separate bootstrap root):
- Enable **Versioning** (protects against accidental state overwrite/corruption).
- Enable **Server-Side Encryption** (`AES256` or `aws:kms`).
- Enable **Block Public Access** (all 4 settings `true`).
- With **Terraform 1.10+**, `use_lockfile = true` stores a `.tflock` file next to the state object in S3, replacing the deprecated `dynamodb_table` lock table. Ensure the CI/operator IAM role has `s3:DeleteObject` scoped to `*.tflock` (not the state file itself).

Then configure `backend "s3"` in `infra/terraform/aws/prod/versions.tf`:
```hcl
terraform {
  required_version = ">= 1.15.0"

  backend "s3" {
    bucket       = "<your-tfstate-bucket>"
    key          = "category-seo/prod/terraform.tfstate"
    region       = "eu-central-1"
    encrypt      = true
    use_lockfile = true
  }
}
```

### Step 3: Initialize, Validate, Plan, Apply
```bash
terraform -chdir=infra/terraform/aws/prod init
terraform -chdir=infra/terraform/aws/prod fmt -check -recursive
terraform -chdir=infra/terraform/aws/prod validate
terraform -chdir=infra/terraform/aws/prod plan -var-file="prod.tfvars" -out=tfplan
# Review tfplan carefully before applying:
terraform -chdir=infra/terraform/aws/prod apply tfplan
```
*(In `local/`, omit `backend "s3"` and run `terraform -chdir=infra/terraform/local validate`.)*

### Step 4: Tracing `SITEMAP_S3_BUCKET` & Runtime Config End to End
1. **Terraform creates the bucket:** `aws_s3_bucket.sitemaps` in `aws/prod/s3.tf` produces `aws_s3_bucket.sitemaps.bucket` (exported in `outputs.tf` as `sitemap_bucket_name`).
2. **Terraform grants runtime access:** `aws_iam_policy.sitemap_s3` (`aws/prod/iam.tf`) attaches `s3:ListBucket` (with `s3:prefix = ["sitemaps/*"]`) and `s3:GetObject` / `s3:PutObject` / `s3:AbortMultipartUpload` on `.../sitemaps/*` to `aws_iam_role.ecs_task` (no static AWS keys).
3. **ECS task injects aligned env vars & secrets (`aws/prod/ecs.tf` → `application-prod.yaml`):**
   - `DB_URL` (with `?sslmode=verify-full&sslrootcert=/etc/ssl/certs/aws-rds-global-bundle.pem`, bundled in `Dockerfile`), `DB_USERNAME`, `DB_PASSWORD`, `ADMIN_API_KEY` (from Secrets Manager; blank fails closed with `403`, and `aws_lb_listener_rule.block_sitemap_admin` in `alb.tf` blocks `/api/v1/sitemaps` and `/api/v1/sitemaps/*` publicly), `KAFKA_BOOTSTRAP_SERVERS`, `AWS_REGION`, `SITEMAP_S3_BUCKET`, `SEO_BASE_URL` (`var.shop_base_url`), `SEO_SITEMAP_PUBLIC_BASE_URL` (`https://${cloudfront_domain}`), `SITEMAP_SCHEDULING_ENABLED` (`"false"`), `SERVER_PORT` (`8080`), `MANAGEMENT_SERVER_PORT` (`8081`).
   - `SITEMAP_S3_BUCKET` binds to `seo.s3.sitemap-bucket` in `S3Properties.java`; `S3Config.java` uses `DefaultCredentialsProvider` (picking up the ECS Task Role automatically) with `path-style-access: false` and explicit `30s`/`10s` timeouts.
   - MSK IAM auth works out of the box: `pom.xml` already includes `software.amazon.msk:aws-msk-iam-auth:2.4.1`, and `application-prod.yaml` configures `SASL_SSL` + `AWS_MSK_IAM` with `spring.kafka.admin.auto-create: false`. Pre-create `catalog.products.updated`, `catalog.products.updated-retry-1000`, `catalog.products.updated-retry-2000`, and `catalog.products.updated.dlt` operationally (matches `aws_msk_configuration.main` `auto.create.topics.enable=false`).
   - Health checks match on port `8081` (`/actuator/health/readiness`) across `Dockerfile` `HEALTHCHECK`, `docker-compose.yaml` (`MANAGEMENT_SERVER_PORT=8081`), `aws/prod/alb.tf`, `aws/prod/ecs.tf`, and `application-prod.yaml`.
4. **Optional SSM Parameter Store *(Reference / Next Step for prod)*:** `infra/terraform/local/ssm.tf` models `/seo/local/config/base-url` and `/seo/local/config/sitemap-bucket`. Note that `pom.xml` has no Spring Cloud AWS SSM starter, so SSM values must be injected via ECS `secrets` / deployment env vars unless you add that dependency.

### Step 5: Safe `terraform destroy`
- **LocalStack (`local/`):** Safe to tear down locally, though `local/s3.tf` leaves `force_destroy` at its default (`false`), so empty the bucket first if destroying non-empty LocalStack buckets.
- **Production (`aws/prod/`):** Intentionally protected against accidental deletion:
  - `force_destroy = false` on both `sitemaps` and `alb_logs` buckets.
  - `lifecycle { prevent_destroy = true }` on `aws_s3_bucket.sitemaps`, CloudFront, RDS, MSK, ALB, and both KMS keys.
  - `enable_deletion_protection = true` on the ALB and `deletion_protection = true` on RDS.
  - Destroying prod requires explicitly removing those guards in a reviewed change and confirming snapshots/backups first.

---

## 5. LocalStack vs. AWS Prod Differences

| Dimension                               | Local (`infra/terraform/local/`)                                                                                                                                                                                                                                           | AWS Prod (`infra/terraform/aws/prod/`)                                                                                                                             |
|:----------------------------------------|:---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| **Endpoint**                            | `http://localhost:4566` (`endpoints { s3; ssm }`)                                                                                                                                                                                                                          | Real AWS regional endpoints (`eu-central-1`)                                                                                                                       |
| **S3 Path Style**                       | `s3_use_path_style = true` / `path-style-access: true`                                                                                                                                                                                                                     | `s3_use_path_style = false` / `path-style-access: false`                                                                                                           |
| **Credentials**                         | Dummy `test`/`test` + `skip_*` flags                                                                                                                                                                                                                                       | AWS SDK `DefaultCredentialsProvider` via ECS Task Role (no static keys)                                                                                            |
| **State Backend**                       | Local `terraform.tfstate` (gitignored)                                                                                                                                                                                                                                     | Remote `backend "s3"` with `encrypt = true` & `use_lockfile = true` *(TODO)*                                                                                       |
| **Bucket Name**                         | `category-seo-sitemaps-local` *(consistent across `local/`, `init-s3.sh`, `application-local.yaml`, `docker-compose.yaml`)*                                                                                                                                                | `${project_name}-sitemaps-${environment}-<account_id>`                                                                                                             |
| **`force_destroy` / `prevent_destroy`** | `force_destroy` unset (`false` default; `true` acceptable locally)                                                                                                                                                                                                         | `force_destroy = false` and `prevent_destroy = true` on `sitemaps`                                                                                                 |
| **S3 Lifecycle**                        | Noncurrent version expiration (`30` days)                                                                                                                                                                                                                                  | `sitemaps`: noncurrent expiration (`90` days) + abort incomplete multipart (`7` days). `alb_logs`: expiration (`90` days) + abort incomplete multipart (`7` days). |
| **IAM / Access**                        | Not modeled locally; `DenyInsecureTransport` noted as prod-parity (LocalStack listens on HTTP)                                                                                                                                                                             | Separate Execution Role & Task Role (`/sitemaps/*`); CloudFront OAC (`sigv4`) for private reads                                                                    |
| **Scheduling**                          | `seo.sitemap.scheduling-enabled: false`                                                                                                                                                                                                                                    | Defaults to `false` in both `application-prod.yaml` and `ecs.tf` (enable with `SitemapPublishLock`, or add EventBridge Scheduler)                                  |
| **LocalStack Version / Token**          | `docker-compose.yaml` pins `localstack/localstack:4.0` (no `LOCALSTACK_AUTH_TOKEN` required). **Note:** LocalStack releases from `2026.03+` may require `LOCALSTACK_AUTH_TOKEN` for Community/unified images; do not upgrade past `4.14.0` without confirming token setup. | N/A                                                                                                                                                                |

---

## 6. Security, Cost & State Hygiene Checklist

- [ ] **Never commit state or real vars:** Keep `*.tfstate`, `*.tfstate.*`, `*.tfvars`, `*.tfvars.json`, `**/.terraform/**`, `.idea/`, `*.iml`, and `project-structure.txt` in `.gitignore` (commit `*.tfvars.example` and `.terraform.lock.hcl` instead).
- [ ] **Secrets in state warning:** Terraform stores *every* managed attribute (including secret strings) in plaintext inside `terraform.tfstate`. This repo avoids plaintext DB passwords in state by using RDS `manage_master_user_password = true` and an empty `aws_secretsmanager_secret` container. Populate runtime secret values outside Terraform.
- [ ] **No provider binaries in Git:** Never commit `.terraform/` directories.
- [ ] **CI/CD auth:** Use **GitHub Actions OIDC** (`aws-actions/configure-aws-credentials`) to assume a scoped deploy role — never store long-lived AWS access keys in repository secrets.
- [ ] **Rough cost awareness (`aws/prod/`):**
  - *Low / pennies:* S3 sitemap storage, SSM String parameters, CloudWatch logs (30d retention), KMS keys (~$1/key/month).
  - *Significant always-on costs:* **3× NAT Gateways** (one per AZ), **RDS Multi-AZ `db.r6g.large`**, **MSK 3× `kafka.m5.large` brokers**, **2–6 ECS Fargate tasks** (`1 vCPU / 2 GB` each), **4 Interface VPC endpoints**, and ALB/CloudFront traffic. Review sizing before applying to a real account.

---

## 7. Troubleshooting Quick Reference

| Symptom                                                         | Likely Cause                                                                                                                                                                                            | Fix                                                                                                                                                                                    |
|:----------------------------------------------------------------|:--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|:---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `Error: Inconsistent dependency lock file` / provider mismatch  | Running `terraform init` after changing `required_providers` or copying `.terraform.lock.hcl` across OSes                                                                                               | Run `terraform init -upgrade` intentionally, or `terraform providers lock -platform=linux_amd64 -platform=windows_amd64` and commit `.terraform.lock.hcl`.                             |
| `Error acquiring the state lock` (`.tflock`)                    | Another apply is running, or a previous run crashed leaving `<key>.tflock` in S3                                                                                                                        | Confirm no active CI/teammate run is in flight, then use `terraform force-unlock <LOCK_ID>` (or inspect/remove the stale `.tflock` object only if sure).                               |
| `NoSuchBucket` / wrong region                                   | Bucket not created, typo in `SITEMAP_S3_BUCKET`, or mismatch between `AWS_REGION` and bucket region                                                                                                     | Verify bucket exists with `aws s3api head-bucket --bucket <name>` and check `AWS_REGION` matches `eu-central-1`. Locally, re-run `docker logs seo-localstack` or `awslocal s3 mb`.     |
| `AccessDenied` on ECS startup vs. runtime                       | Missing policy on **Execution Role** (image pull, CloudWatch logs, reading `DB_USERNAME`/`DB_PASSWORD` from Secrets Manager) vs. **Task Role** (S3 `PutObject`/`ListBucket`, MSK IAM `kafka-cluster:*`) | Check which AWS API failed in CloudWatch/CloudTrail: startup pull/secret failures belong on `aws_iam_role.ecs_execution`; runtime S3/Kafka failures belong on `aws_iam_role.ecs_task`. |
| `InvalidBucketName` / `BucketAlreadyExists`                     | S3 bucket names are globally unique across all AWS accounts and must be lowercase DNS-safe                                                                                                              | Include the AWS account ID suffix (`${var.project_name}-sitemaps-${var.environment}-${data.aws_caller_identity.current.account_id}`), as in `aws/prod/s3.tf`.                          |
| Windows Git Bash path mangling (`C:/Program Files/Git/opt/...`) | MSYS2/UCRT64 converts leading `/` arguments to Windows paths                                                                                                                                            | Prefix commands with `MSYS_NO_PATHCONV=1`, double the leading slash (`//opt/...`), or run them in PowerShell.                                                                          |

---

## 8. Operations & Failure Recovery

- **`ADMIN_API_KEY` secret format:** Because `aws/prod/ecs.tf:144` injects `${aws_secretsmanager_secret.admin_api_key.arn}:ADMIN_API_KEY::`, populate the secret outside Terraform as JSON:
  ```bash
  aws secretsmanager put-secret-value \
    --secret-id "<prefix>/api/admin-key" \
    --secret-string '{"ADMIN_API_KEY":"<generated-strong-key>"}'
  ```
- **MSK topics & forced republish:** Pre-create all 4 topics listed in [Section 4 Step 4](#step-4-tracing-sitemap_s3_bucket--runtime-config-end-to-end) (`catalog.products.updated`, `-retry-1000`, `-retry-2000`, `.dlt`). For manual full rebuilds of clean locales (e.g., after bucket restore or cross-locale `hreflang` updates in a quiet locale), use `?force=true` as documented in [Readme.md](../../Readme.md#end-to-end-smoke-test).
- **Inspect & replay `.dlt` messages:** Conditional `UPSERT` (`eventVersion` guard) makes replaying valid records safe. Inspect and replay `catalog.products.updated.dlt` from a Kafka client host with `SASL_SSL`/`AWS_MSK_IAM` (or local `seo-kafka`):
  ```bash
  # Inspect DLT headers/keys/payloads
  kafka-console-consumer.sh --bootstrap-server "$KAFKA_BOOTSTRAP_SERVERS" \
    --topic catalog.products.updated.dlt --from-beginning --max-messages 20 \
    --property print.key=true --property print.headers=true

  # Replay repaired JSON records (keyed by productId) back to the main topic
  kafka-console-producer.sh --bootstrap-server "$KAFKA_BOOTSTRAP_SERVERS" \
    --topic catalog.products.updated --property parse.key=true --property key.separator=: < repaired.txt
  ```
- **Orphaned PostgreSQL advisory lock recovery:** If a crashed task leaves a session-level `SitemapPublishLock` held (causing persistent `skippedLocked: true`), inspect the holder and terminate only after confirming no active publish is running:
  ```sql
  SELECT a.pid, a.usename, a.application_name, a.state, a.query_start, l.objid, l.classid
  FROM pg_locks l
  JOIN pg_stat_activity a ON a.pid = l.pid
  WHERE l.locktype = 'advisory' AND l.granted = true;

  SELECT pg_terminate_backend(<pid>);
  ```
