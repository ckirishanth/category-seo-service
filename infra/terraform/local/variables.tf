variable "aws_region" {
  description = "AWS region for deploying SEO infrastructure"
  type        = string
  default     = "eu-central-1"
}

variable "environment" {
  description = "Deployment environment (e.g., local, dev, prod)"
  type        = string
  default     = "local"
}

variable "project_name" {
  description = "Service or project prefix used for resource naming"
  type        = string
  default     = "category-seo"
}

variable "team" {
  description = "Owning engineering team for cost allocation and governance"
  type        = string
  default     = "seo-platform"
}

variable "shop_base_url" {
  description = "Canonical base URL used for SEO metadata and XML sitemaps"
  type        = string
  default     = "https://www.krishlab.de"
}

variable "localstack_endpoint" {
  description = "LocalStack gateway URL when use_localstack is true"
  type        = string
  default     = "http://localhost:4566"
}