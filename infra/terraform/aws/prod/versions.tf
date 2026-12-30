terraform {
  required_version = ">= 1.15.0"

  # Ready-to-enable remote state template (waiting on a real AWS account and a
  # pre-existing versioned, encrypted, Block-Public-Access bootstrap S3 bucket):
  # backend "s3" {
  #   bucket       = "<your-tfstate-bucket>"
  #   key          = "category-seo/prod/terraform.tfstate"
  #   region       = "eu-central-1"
  #   encrypt      = true
  #   use_lockfile = true  # Terraform 1.10+ native S3 locking (replaces deprecated dynamodb_table)
  # }

  required_providers {
    aws = {
      source  = "hashicorp/aws"
      version = "~> 6.0"
    }
  }
}