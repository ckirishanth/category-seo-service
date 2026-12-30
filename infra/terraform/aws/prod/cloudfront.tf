
# OAC signs origin requests with SigV4 so the S3 bucket can remain strictly private
# (replaces legacy Origin Access Identity).
resource "aws_cloudfront_origin_access_control" "sitemaps" {
  name                              = "${local.name_prefix}-s3-oac"
  description                       = "Private access from CloudFront to sitemap S3 bucket."
  origin_access_control_origin_type = "s3"
  signing_behavior                  = "always"
  signing_protocol                  = "sigv4"
}

resource "aws_cloudfront_distribution" "sitemaps" {
  enabled         = true
  is_ipv6_enabled = true
  comment         = "Public delivery for ${local.name_prefix} sitemaps."

  price_class = "PriceClass_All"

  origin {
    domain_name              = aws_s3_bucket.sitemaps.bucket_regional_domain_name
    origin_id                = "private-sitemap-s3-origin"
    origin_access_control_id = aws_cloudfront_origin_access_control.sitemaps.id
  }

  default_cache_behavior {
    target_origin_id       = "private-sitemap-s3-origin"
    viewer_protocol_policy = "redirect-to-https"

    allowed_methods = ["GET", "HEAD"]
    cached_methods  = ["GET", "HEAD"]

    compress = true

    # Custom short-TTL policy keeps sitemap-index.xml fresh while enabling gzip/brotli at the edge.
    cache_policy_id = aws_cloudfront_cache_policy.sitemaps.id
  }

  restrictions {
    geo_restriction {
      restriction_type = "none"
    }
  }

  viewer_certificate {
    cloudfront_default_certificate = true
  }

  tags = {
    Name = "${local.name_prefix}-sitemap-cdn"
  }

  lifecycle {
    prevent_destroy = true
  }
}


resource "aws_cloudfront_cache_policy" "sitemaps" {
  name        = "${local.name_prefix}-sitemap-cache"
  comment     = "Short-lived caching for generated sitemap XML."
  min_ttl     = 0
  default_ttl = 300
  max_ttl     = 3600

  parameters_in_cache_key_and_forwarded_to_origin {
    enable_accept_encoding_gzip   = true
    enable_accept_encoding_brotli = true

    cookies_config {
      cookie_behavior = "none"
    }

    headers_config {
      header_behavior = "none"
    }

    query_strings_config {
      query_string_behavior = "none"
    }
  }
}

