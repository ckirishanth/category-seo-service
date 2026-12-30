# category-seo Workspace Rules

- Stack: Java 25, Spring Boot 4.2.x, Jackson 3 (Kafka/MVC/JSONB), PostgreSQL 17, Flyway, Kafka 4.4, AWS S3 SDK v2.
- Verification loop: After every code, SQL, YAML, or `pom.xml` change run `.\mvnw.cmd clean verify` (use `docker.exe` on Windows if needed) and verify JaCoCo line coverage >= 80%.
- Scope guard: Do NOT add new features, redesign packages, or change public API/database contracts without approval. Prefer minimal, surgical fixes over rewrites.
- Migrations: Never modify existing `V1`–`V4` Flyway SQL unless explicitly approved; add a new sequential migration instead.
- LocalStack / Terraform: Do NOT upgrade LocalStack past `4.14.0`, run `terraform apply`/`destroy`, or touch real AWS resources / `terraform.tfstate`.
- Security: Never hardcode credentials, static AWS keys, or commit `*.tfstate` / real `*.tfvars`. Return RFC 9457 `ProblemDetail` without leaking stack traces.
- Docs: Never claim unimplemented features in `README.md` or ADRs.