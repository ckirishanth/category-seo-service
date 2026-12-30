
# RDS can place the primary and standby instances in separate AZs.
# The subnet group includes all three private data subnets.

resource "aws_db_subnet_group" "postgres" {
  name        = "${local.name_prefix}-db-subnets"
  description = "Private subnets for the PostgreSQL database."

  subnet_ids = aws_subnet.data[*].id

  tags = {
    Name = "${local.name_prefix}-db-subnets"
  }
}

# Enhanced Monitoring role for RDS.
resource "aws_iam_role" "rds_monitoring" {
  name = "${local.name_prefix}-rds-monitoring"

  assume_role_policy = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Effect = "Allow"
      Principal = {
        Service = "monitoring.rds.amazonaws.com"
      }
      Action = "sts:AssumeRole"
    }]
  })
}

resource "aws_iam_role_policy_attachment" "rds_monitoring" {
  role = aws_iam_role.rds_monitoring.name

  policy_arn = "arn:aws:iam::aws:policy/service-role/AmazonRDSEnhancedMonitoringRole"
}

# PostgreSQL database.
resource "aws_db_instance" "postgres" {
  identifier = "${local.name_prefix}-postgres"

  engine         = "postgres"
  engine_version = var.postgres_engine_version
  instance_class = var.db_instance_class

  db_name  = "seodb"
  username = "seo_admin"
  port     = 5432

  # RDS generates and manages the master password.
  manage_master_user_password   = true
  master_user_secret_kms_key_id = aws_kms_key.rds.arn

  # Storage encryption.
  storage_type          = "gp3"
  allocated_storage     = 100
  max_allocated_storage = 500
  storage_encrypted     = true
  kms_key_id            = aws_kms_key.rds.arn

  # Private networking and high availability.
  db_subnet_group_name   = aws_db_subnet_group.postgres.name
  vpc_security_group_ids = [aws_security_group.rds.id]
  publicly_accessible    = false
  multi_az               = true

  # Backups and maintenance.
  backup_retention_period     = 14
  backup_window               = "01:00-02:00"
  maintenance_window          = "sun:03:00-sun:04:00"
  auto_minor_version_upgrade  = true
  allow_major_version_upgrade = false
  apply_immediately           = false

  # Monitoring.
  monitoring_interval = 60
  monitoring_role_arn = aws_iam_role.rds_monitoring.arn

  enabled_cloudwatch_logs_exports = [
    "postgresql",
    "upgrade"
  ]

  # Protect production data.
  deletion_protection = true
  skip_final_snapshot = false

  final_snapshot_identifier = "${local.name_prefix}-postgres-final"
  copy_tags_to_snapshot     = true

  tags = {
    Name      = "${local.name_prefix}-postgres"
    DataClass = "Sensitive"
  }

  depends_on = [
    aws_iam_role_policy_attachment.rds_monitoring
  ]

  lifecycle {
    prevent_destroy = true
  }
}

