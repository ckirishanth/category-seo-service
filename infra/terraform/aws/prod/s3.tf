data "aws_caller_identity" "current" {}

locals {
  sitemap_bucket_name = "${var.project_name}-sitemaps-${var.environment}-${data.aws_caller_identity.current.account_id}"
}



# --------------------------------------------------
# S3 Sitemap Bucket
# --------------------------------------------------

resource "aws_s3_bucket" "sitemaps" {
  bucket = local.sitemap_bucket_name
  # Prevent Terraform destroy from wiping live production sitemap artifacts.
  force_destroy = false

  tags = {
    Name      = local.sitemap_bucket_name
    Purpose   = "SEO sitemap storage"
    DataClass = "Application"
  }

  lifecycle {
    prevent_destroy = true
  }
}

# --------------------------------------------------
# Block All Public Access
# --------------------------------------------------

resource "aws_s3_bucket_public_access_block" "sitemaps" {
  bucket = aws_s3_bucket.sitemaps.id

  block_public_acls       = true
  block_public_policy     = true
  ignore_public_acls      = true
  restrict_public_buckets = true
}

# --------------------------------------------------
# Bucket Ownership
# --------------------------------------------------

resource "aws_s3_bucket_ownership_controls" "sitemaps" {
  bucket = aws_s3_bucket.sitemaps.id

  rule {
    object_ownership = "BucketOwnerEnforced"
  }
}

# --------------------------------------------------
# Versioning
# --------------------------------------------------

resource "aws_s3_bucket_versioning" "sitemaps" {
  bucket = aws_s3_bucket.sitemaps.id

  versioning_configuration {
    status = "Enabled"
  }
}

# --------------------------------------------------
# Server-side Encryption
# --------------------------------------------------

resource "aws_s3_bucket_server_side_encryption_configuration" "sitemaps" {
  bucket = aws_s3_bucket.sitemaps.id

  rule {
    apply_server_side_encryption_by_default {
      sse_algorithm = "AES256"
    }
  }
}

# --------------------------------------------------
# Lifecycle Management
# --------------------------------------------------

resource "aws_s3_bucket_lifecycle_configuration" "sitemaps" {
  bucket = aws_s3_bucket.sitemaps.id

  # Explicit empty filter {} applies each rule bucket-wide (AWS provider v5/v6
  # deprecates rule.prefix). Aborting incomplete uploads prevents orphan storage costs.
  # Note: S3 lifecycle filter prefixes do NOT support wildcards (sitemaps/*/runs/* would
  # match a literal '*'), and expiring active runs by age can break idle locales whose
  # sitemap-index.xml still references the last run. Use per-locale prefixes or object
  # tagging (plus run-cleanup after publishing) if expiring superseded run shards.
  rule {
    id     = "cleanup-old-versions"
    status = "Enabled"

    filter {}

    noncurrent_version_expiration {
      noncurrent_days = 90
    }
  }

  rule {
    id     = "abort-incomplete-multipart-uploads"
    status = "Enabled"

    filter {}

    abort_incomplete_multipart_upload {
      days_after_initiation = 7
    }
  }
}

# --------------------------------------------------
# Deny Insecure Transport
# --------------------------------------------------

data "aws_iam_policy_document" "sitemap_bucket" {
  statement {
    sid    = "DenyInsecureTransport"
    effect = "Deny"

    actions = ["s3:*"]

    resources = [
      aws_s3_bucket.sitemaps.arn,
      "${aws_s3_bucket.sitemaps.arn}/*"
    ]

    principals {
      type        = "*"
      identifiers = ["*"]
    }

    condition {
      test     = "Bool"
      variable = "aws:SecureTransport"
      values   = ["false"]
    }
  }
  statement {
    sid    = "AllowCloudFrontReadSitemaps"
    effect = "Allow"

    principals {
      type        = "Service"
      identifiers = ["cloudfront.amazonaws.com"]
    }

    actions = ["s3:GetObject"]

    resources = ["${aws_s3_bucket.sitemaps.arn}/*"]

    # AWS:SourceArn prevents confused-deputy access from other CloudFront distributions.
    condition {
      test     = "StringEquals"
      variable = "AWS:SourceArn"
      values   = [aws_cloudfront_distribution.sitemaps.arn]
    }
  }
}

resource "aws_s3_bucket_policy" "sitemaps" {

  bucket = aws_s3_bucket.sitemaps.id
  policy = data.aws_iam_policy_document.sitemap_bucket.json

  depends_on = [
    aws_s3_bucket_public_access_block.sitemaps
  ]




}


# Gateway endpoint keeps ECS -> S3 traffic off the NAT Gateway, cutting data transfer costs.
resource "aws_vpc_endpoint" "s3" {
  vpc_id            = aws_vpc.main.id
  service_name      = "com.amazonaws.${var.aws_region}.s3"
  vpc_endpoint_type = "Gateway"

  route_table_ids = aws_route_table.app[*].id

  tags = {
    Name = "${local.name_prefix}-s3-gateway-endpoint"
  }
}


resource "aws_s3_bucket" "alb_logs" {
  bucket = "${var.project_name}-alb-logs-${var.environment}-${data.aws_caller_identity.current.account_id}"

  force_destroy = false

  tags = {
    Name      = "${local.name_prefix}-alb-logs"
    DataClass = "Operational"
  }
}

resource "aws_s3_bucket_public_access_block" "alb_logs" {
  bucket = aws_s3_bucket.alb_logs.id

  block_public_acls       = true
  ignore_public_acls      = true
  block_public_policy     = true
  restrict_public_buckets = true
}

resource "aws_s3_bucket_ownership_controls" "alb_logs" {
  bucket = aws_s3_bucket.alb_logs.id

  rule {
    object_ownership = "BucketOwnerEnforced"
  }
}

resource "aws_s3_bucket_server_side_encryption_configuration" "alb_logs" {
  bucket = aws_s3_bucket.alb_logs.id

  rule {
    apply_server_side_encryption_by_default {
      sse_algorithm = "AES256"
    }
  }
}

resource "aws_s3_bucket_lifecycle_configuration" "alb_logs" {
  bucket = aws_s3_bucket.alb_logs.id

  rule {
    id     = "expire-alb-access-logs"
    status = "Enabled"

    filter {}

    expiration {
      days = 90
    }

    abort_incomplete_multipart_upload {
      days_after_initiation = 7
    }
  }
}


data "aws_elb_service_account" "main" {}

data "aws_iam_policy_document" "alb_logs" {
  statement {
    sid    = "AllowALBLogDelivery"
    effect = "Allow"

    principals {
      type        = "AWS"
      identifiers = [data.aws_elb_service_account.main.arn]
    }

    actions = ["s3:PutObject"]

    resources = [
      "${aws_s3_bucket.alb_logs.arn}/AWSLogs/${data.aws_caller_identity.current.account_id}/*"
    ]
  }

  statement {
    sid    = "DenyInsecureTransport"
    effect = "Deny"

    principals {
      type        = "*"
      identifiers = ["*"]
    }

    actions = ["s3:*"]
    resources = [
      aws_s3_bucket.alb_logs.arn,
      "${aws_s3_bucket.alb_logs.arn}/*"
    ]

    condition {
      test     = "Bool"
      variable = "aws:SecureTransport"
      values   = ["false"]
    }
  }
}

resource "aws_s3_bucket_policy" "alb_logs" {
  bucket = aws_s3_bucket.alb_logs.id
  policy = data.aws_iam_policy_document.alb_logs.json

  depends_on = [
    aws_s3_bucket_public_access_block.alb_logs
  ]
}


