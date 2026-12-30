
# --------------------------------------------------
# ECS Task Execution Role
# --------------------------------------------------

# Task Execution Role: used by the ECS agent at startup to pull images, push logs,
# and inject Secrets Manager values. Kept separate from the runtime Task Role.
resource "aws_iam_role" "ecs_execution" {
  name = "${local.name_prefix}-ecs-execution-role"

  assume_role_policy = jsonencode({
    Version = "2012-10-17"

    Statement = [
      {
        Effect = "Allow"

        Principal = {
          Service = "ecs-tasks.amazonaws.com"
        }

        Action = "sts:AssumeRole"
      }
    ]
  })

  tags = {
    Name = "${local.name_prefix}-ecs-execution-role"
  }
}

# AWS-managed policy:
# ECR image pull and CloudWatch Logs permissions.

resource "aws_iam_role_policy_attachment" "ecs_execution_managed" {
  role = aws_iam_role.ecs_execution.name

  policy_arn = "arn:aws:iam::aws:policy/service-role/AmazonECSTaskExecutionRolePolicy"
}

# --------------------------------------------------
# ECS Task Role
# --------------------------------------------------

# Task Role: assumed by the application container at runtime for S3 and MSK IAM access.
resource "aws_iam_role" "ecs_task" {
  name = "${local.name_prefix}-ecs-task-role"

  assume_role_policy = jsonencode({
    Version = "2012-10-17"

    Statement = [
      {
        Effect = "Allow"

        Principal = {
          Service = "ecs-tasks.amazonaws.com"
        }

        Action = "sts:AssumeRole"
      }
    ]
  })

  tags = {
    Name = "${local.name_prefix}-ecs-task-role"
  }
}


# --------------------------------------------------
# ECS Task - Sitemap S3 Access
# --------------------------------------------------

resource "aws_iam_policy" "sitemap_s3" {
  name        = "${local.name_prefix}-sitemap-s3-policy"
  description = "Allow the application to manage sitemap objects."

  policy = jsonencode({
    Version = "2012-10-17"

    Statement = [
      {
        Sid    = "ListSitemapBucket"
        Effect = "Allow"

        Action = [
          "s3:ListBucket"
        ]

        Resource = aws_s3_bucket.sitemaps.arn

        Condition = {
          StringLike = {
            "s3:prefix" = ["sitemaps/*"]
          }
        }
      },
      {
        Sid    = "ManageSitemapObjects"
        Effect = "Allow"

        Action = [
          "s3:GetObject",
          "s3:PutObject",
          "s3:AbortMultipartUpload"
        ]

        Resource = "${aws_s3_bucket.sitemaps.arn}/sitemaps/*"
      }
    ]
  })

  tags = local.common_tags
}

resource "aws_iam_role_policy_attachment" "ecs_sitemap_s3" {
  role       = aws_iam_role.ecs_task.name
  policy_arn = aws_iam_policy.sitemap_s3.arn
}


resource "aws_iam_role_policy" "ecs_application_db_secret" {
  name = "${local.name_prefix}-read-application-db-secret"
  role = aws_iam_role.ecs_execution.name

  policy = jsonencode({
    Version = "2012-10-17"

    Statement = [
      {
        Sid    = "ReadApplicationSecrets"
        Effect = "Allow"
        Action = [
          "secretsmanager:GetSecretValue"
        ]
        Resource = [
          aws_secretsmanager_secret.application_db.arn,
          aws_secretsmanager_secret.admin_api_key.arn
        ]
      },
      {
        Sid    = "DecryptApplicationDatabaseCredentials"
        Effect = "Allow"
        Action = [
          "kms:Decrypt"
        ]
        Resource = aws_kms_key.secrets.arn
        # Restricts KMS decrypt calls to requests brokered through Secrets Manager.
        Condition = {
          StringEquals = {
            "kms:ViaService" = "secretsmanager.${var.aws_region}.amazonaws.com"
          }
        }
      }
    ]
  })
}


resource "aws_iam_policy" "kafka_application" {
  name        = "${local.name_prefix}-kafka-policy"
  description = "Allow the application to produce and consume Kafka events."

  policy = jsonencode({
    Version = "2012-10-17"

    Statement = [
      {
        Sid    = "ConnectToKafkaCluster"
        Effect = "Allow"

        Action = [
          "kafka-cluster:Connect",
          "kafka-cluster:DescribeCluster"
        ]

        Resource = aws_msk_cluster.main.arn
      },
      {
        Sid    = "AccessKafkaTopics"
        Effect = "Allow"

        Action = [
          "kafka-cluster:DescribeTopic",
          "kafka-cluster:ReadData",
          "kafka-cluster:WriteData"
        ]

        # MSK IAM topic/group ARNs replace ":cluster/" with ":topic/" or ":group/".
        Resource = "${replace(aws_msk_cluster.main.arn, ":cluster/", ":topic/")}/*"
      },
      {
        Sid    = "AccessKafkaConsumerGroups"
        Effect = "Allow"

        Action = [
          "kafka-cluster:DescribeGroup",
          "kafka-cluster:AlterGroup"
        ]

        Resource = "${replace(aws_msk_cluster.main.arn, ":cluster/", ":group/")}/*"
      }
    ]
  })
}

resource "aws_iam_role_policy_attachment" "ecs_kafka" {
  role       = aws_iam_role.ecs_task.name
  policy_arn = aws_iam_policy.kafka_application.arn
}

