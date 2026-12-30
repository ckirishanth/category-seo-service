
resource "aws_ecs_cluster" "main" {
  name = "${local.name_prefix}-cluster"

  setting {
    name  = "containerInsights"
    value = "enabled"
  }

  tags = {
    Name = "${local.name_prefix}-cluster"
  }
}

resource "aws_cloudwatch_log_group" "application" {
  name              = "/ecs/${local.name_prefix}/application"
  retention_in_days = 30

  tags = {
    Name = "${local.name_prefix}-application-logs"
  }
}

resource "aws_ecs_task_definition" "application" {
  family                   = "${local.name_prefix}-service"
  requires_compatibilities = ["FARGATE"]
  network_mode             = "awsvpc"

  cpu    = "1024"
  memory = "2048"

  execution_role_arn = aws_iam_role.ecs_execution.arn
  task_role_arn      = aws_iam_role.ecs_task.arn

  runtime_platform {
    operating_system_family = "LINUX"
    cpu_architecture        = "X86_64"
  }

  ephemeral_storage {
    size_in_gib = 30
  }

  # Writable /tmp mount required under readonlyRootFilesystem for JVM hsperfdata,
  # Tomcat work files, and Kafka native compression libraries (lz4/zstd/snappy).
  volume {
    name = "tmp"
  }

  container_definitions = jsonencode([
    {
      name                   = "catalog-seo-service"
      image                  = var.container_image
      essential              = true
      readonlyRootFilesystem = true
      # Exceeds combined Spring shutdown phase (30s) + Kafka listener shutdown timeout (25s) = 55s (Fargate max 120s).
      stopTimeout = 90
      linuxParameters = {
        initProcessEnabled = true
        capabilities = {
          drop = ["ALL"]
        }
      }
      mountPoints = [
        {
          sourceVolume  = "tmp"
          containerPath = "/tmp"
          readOnly      = false
        }
      ]
      portMappings = [
        {
          name          = "application"
          containerPort = 8080
          hostPort      = 8080
          protocol      = "tcp"
        },
        {
          name          = "management"
          containerPort = 8081
          hostPort      = 8081
          protocol      = "tcp"
        }
      ]

      environment = [
        {
          name  = "SPRING_PROFILES_ACTIVE"
          value = "prod"
        },
        {
          name  = "SERVER_PORT"
          value = "8080"
        },
        {
          name  = "MANAGEMENT_SERVER_PORT"
          value = "8081"
        },
        {
          name  = "DB_URL"
          value = "jdbc:postgresql://${aws_db_instance.postgres.address}:${aws_db_instance.postgres.port}/${aws_db_instance.postgres.db_name}?sslmode=verify-full&sslrootcert=/etc/ssl/certs/aws-rds-global-bundle.pem"
        },
        {
          name  = "AWS_REGION"
          value = var.aws_region
        },
        {
          name  = "SITEMAP_S3_BUCKET"
          value = aws_s3_bucket.sitemaps.bucket
        },
        {
          name  = "SEO_BASE_URL"
          value = var.shop_base_url
        },
        {
          # Public CDN origin used for <sitemap><loc> entries in sitemap-index.xml.
          # Override with a custom ACM-backed CloudFront alias domain when configured.
          name  = "SEO_SITEMAP_PUBLIC_BASE_URL"
          value = "https://${aws_cloudfront_distribution.sitemaps.domain_name}"
        },
        {
          # Set to "true" if relying on in-app cron + PostgreSQL SitemapPublishLock,
          # or leave "false" when triggering publishes via EventBridge Scheduler.
          name  = "SITEMAP_SCHEDULING_ENABLED"
          value = "false"
        },
        {
          name  = "KAFKA_BOOTSTRAP_SERVERS"
          value = aws_msk_cluster.main.bootstrap_brokers_sasl_iam
        }
      ]

      secrets = [
        {
          name      = "DB_USERNAME"
          valueFrom = "${aws_secretsmanager_secret.application_db.arn}:DB_USERNAME::"
        },
        {
          name      = "DB_PASSWORD"
          valueFrom = "${aws_secretsmanager_secret.application_db.arn}:DB_PASSWORD::"
        },
        {
          name      = "ADMIN_API_KEY"
          valueFrom = "${aws_secretsmanager_secret.admin_api_key.arn}:ADMIN_API_KEY::"
        }
      ]

      logConfiguration = {
        logDriver = "awslogs"
        options = {
          awslogs-group         = aws_cloudwatch_log_group.application.name
          awslogs-region        = var.aws_region
          awslogs-stream-prefix = "application"
        }
      }

      dockerLabels = {
        application = "catalog-seo-service"
        environment = var.environment
      }
    }
  ])

  tags = {
    Name = "${local.name_prefix}-task"
  }
}
