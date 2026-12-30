# LocalStack-only overrides: dummy credentials and skip_* flags avoid real AWS
# STS/IMDS lookups, and s3_use_path_style = true is required for localhost:4566.
# Do not copy these settings into production provider blocks.
provider "aws" {
  region = var.aws_region

  access_key = "test"
  secret_key = "test"

  skip_credentials_validation = true
  skip_metadata_api_check     = true
  skip_requesting_account_id  = true

  s3_use_path_style = true

  endpoints {
    s3  = var.localstack_endpoint
    ssm = var.localstack_endpoint
  }
}