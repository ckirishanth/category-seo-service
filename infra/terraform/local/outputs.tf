output "sitemap_bucket_name" {
  description = "Name of the S3 bucket storing generated XML sitemaps"
  value       = aws_s3_bucket.seo_sitemaps.bucket
}

output "sitemap_bucket_arn" {
  description = "ARN of the S3 bucket for IAM policy attachment"
  value       = aws_s3_bucket.seo_sitemaps.arn
}

output "ssm_base_url_parameter" {
  description = "SSM Parameter Store path for the shop base URL"
  value       = aws_ssm_parameter.shop_base_url.name
}