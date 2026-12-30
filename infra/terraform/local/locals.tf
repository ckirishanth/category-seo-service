locals {
  sitemap_bucket_name = "${var.project_name}-sitemaps-${var.environment}"

  common_tags = {
    Project     = var.project_name
    Team        = var.team
    Environment = var.environment
    ManagedBy   = "terraform"
  }
}