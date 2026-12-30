provider "aws" {
  region = var.aws_region

  # Ready-to-enable account guard (waiting on the target production AWS account ID):
  # allowed_account_ids = ["<your-prod-aws-account-id>"]

  default_tags {
    tags = local.common_tags
  }
}