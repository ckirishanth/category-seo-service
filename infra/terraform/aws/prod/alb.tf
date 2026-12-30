
resource "aws_lb" "application" {
  name               = "${local.name_prefix}-alb"
  load_balancer_type = "application"
  internal           = false

  subnets         = aws_subnet.public[*].id
  security_groups = [aws_security_group.alb.id]

  enable_deletion_protection = true
  enable_http2               = true
  # Hardens against HTTP request smuggling by rejecting malformed header field names.
  drop_invalid_header_fields = true
  idle_timeout               = 60

  access_logs {
    bucket  = aws_s3_bucket.alb_logs.id
    enabled = true
  }

  tags = {
    Name = "${local.name_prefix}-alb"
  }

  depends_on = [
    aws_s3_bucket_policy.alb_logs
  ]

  lifecycle {
    prevent_destroy = true
  }
}

resource "aws_lb_target_group" "application" {
  name        = "${local.name_prefix}-tg"
  port        = 8080
  protocol    = "HTTP"
  target_type = "ip"
  vpc_id      = aws_vpc.main.id

  # Gives in-flight requests time to complete during graceful task shutdown.
  deregistration_delay = 30

  health_check {
    enabled             = true
    protocol            = "HTTP"
    port                = "8081"
    path                = "/actuator/health/readiness"
    matcher             = "200"
    interval            = 30
    timeout             = 5
    healthy_threshold   = 2
    unhealthy_threshold = 3
  }

  tags = {
    Name = "${local.name_prefix}-target-group"
  }
}

resource "aws_lb_listener" "http" {
  load_balancer_arn = aws_lb.application.arn
  port              = 80
  protocol          = "HTTP"

  default_action {
    type = "redirect"

    redirect {
      port        = "443"
      protocol    = "HTTPS"
      status_code = "HTTP_301"
    }
  }
}

resource "aws_lb_listener" "https" {
  load_balancer_arn = aws_lb.application.arn
  port              = 443
  protocol          = "HTTPS"
  certificate_arn   = var.acm_certificate_arn

  ssl_policy = "ELBSecurityPolicy-TLS13-1-2-2021-06"

  default_action {
    type             = "forward"
    target_group_arn = aws_lb_target_group.application.arn
  }
}

resource "aws_lb_listener_rule" "block_sitemap_admin" {
  listener_arn = aws_lb_listener.https.arn
  priority     = 10

  condition {
    path_pattern {
      values = [
        "/api/v1/sitemaps",
        "/api/v1/sitemaps/*"
      ]
    }
  }

  action {
    type = "fixed-response"

    fixed_response {
      # AWS ALB fixed responses only permit text/plain, text/css, text/html, application/javascript, or application/json.
      content_type = "application/json"
      status_code  = "403"
      message_body = jsonencode({
        title  = "Forbidden"
        status = 403
        detail = "Administrative access is not available."
      })
    }
  }
}
