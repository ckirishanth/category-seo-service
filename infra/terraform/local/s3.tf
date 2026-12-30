resource "aws_s3_bucket" "seo_sitemaps" {
  bucket = local.sitemap_bucket_name
  tags   = local.common_tags
}

resource "aws_s3_bucket_versioning" "seo_sitemaps_versioning" {
  bucket = aws_s3_bucket.seo_sitemaps.id
  versioning_configuration {
    status = "Enabled"
  }
}

# Mirror prod Block Public Access locally to catch accidental public ACL/policy changes early.
resource "aws_s3_bucket_public_access_block" "seo_sitemaps" {
  bucket = aws_s3_bucket.seo_sitemaps.id

  block_public_acls       = true
  block_public_policy     = true
  ignore_public_acls      = true
  restrict_public_buckets = true
}

resource "aws_s3_bucket_server_side_encryption_configuration" "seo_sitemaps" {
  bucket = aws_s3_bucket.seo_sitemaps.id

  rule {
    apply_server_side_encryption_by_default {
      sse_algorithm = "AES256"
    }
  }
}

# Reject non-TLS requests in real AWS environments (enforces HTTPS in transit).
# Note: LocalStack typically listens on plain HTTP (http://localhost:4566) and may not
# enforce aws:SecureTransport locally, so this policy primarily validates parity with prod.
resource "aws_s3_bucket_policy" "seo_sitemaps" {
  bucket = aws_s3_bucket.seo_sitemaps.id

  policy = jsonencode({
    Version = "2012-10-17"

    Statement = [{
      Sid       = "DenyInsecureTransport"
      Effect    = "Deny"
      Principal = "*"
      Action    = "s3:*"

      Resource = [
        aws_s3_bucket.seo_sitemaps.arn,
        "${aws_s3_bucket.seo_sitemaps.arn}/*"
      ]

      Condition = {
        Bool = {
          "aws:SecureTransport" = "false"
        }
      }
    }]
  })
}



resource "aws_s3_bucket_lifecycle_configuration" "seo_sitemaps" {
  bucket = aws_s3_bucket.seo_sitemaps.id

  rule {
    id     = "expire-old-sitemap-versions"
    status = "Enabled"

    # Empty filter {} applies the rule bucket-wide; required in AWS provider v5/v6
    # instead of the deprecated rule.prefix attribute.
    filter {}

    noncurrent_version_expiration {
      noncurrent_days = 30
    }
  }
}

# Disables legacy ACLs so access is controlled solely by IAM and bucket policies.
resource "aws_s3_bucket_ownership_controls" "seo_sitemaps" {
  bucket = aws_s3_bucket.seo_sitemaps.id

  rule {
    object_ownership = "BucketOwnerEnforced"
  }
}