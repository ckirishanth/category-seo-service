resource "aws_ssm_parameter" "shop_base_url" {
  name        = "/seo/${var.environment}/config/base-url"
  description = "Canonical base URL used for SEO metadata and sitemaps"
  type        = "String"
  value       = var.shop_base_url
  tags        = local.common_tags
}

resource "aws_ssm_parameter" "sitemap_bucket_name" {
  name        = "/seo/${var.environment}/config/sitemap-bucket"
  description = "Target S3 bucket name for sharded XML sitemaps"
  type        = "String"
  value       = aws_s3_bucket.seo_sitemaps.bucket
  tags        = local.common_tags
}