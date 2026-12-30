
resource "aws_secretsmanager_secret" "application_db" {
  name        = "${local.name_prefix}/database/application"
  description = "Application database credentials for catalog-seo-service."

  kms_key_id              = aws_kms_key.secrets.arn
  recovery_window_in_days = 30

  tags = {
    Name      = "${local.name_prefix}-application-db-secret"
    DataClass = "Sensitive"
  }
}

# Empty secret container; populate the ADMIN_API_KEY value outside Terraform so it never enters state.
resource "aws_secretsmanager_secret" "admin_api_key" {
  name        = "${local.name_prefix}/api/admin-key"
  description = "Admin API key for POST /api/v1/sitemaps/{locale}/publish."

  kms_key_id              = aws_kms_key.secrets.arn
  recovery_window_in_days = 30

  tags = {
    Name      = "${local.name_prefix}-admin-api-key-secret"
    DataClass = "Sensitive"
  }
}
