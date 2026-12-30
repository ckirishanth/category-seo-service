
# --------------------------------------------------
# KMS Key - RDS
# --------------------------------------------------

resource "aws_kms_key" "rds" {
  description             = "Encryption key for ${local.name_prefix} RDS."
  enable_key_rotation     = true
  deletion_window_in_days = 30
  is_enabled              = true
  key_usage               = "ENCRYPT_DECRYPT"

  tags = {
    Name      = "${local.name_prefix}-rds-key"
    DataClass = "Database"
  }

  # Destroying a CMK permanently invalidates encrypted RDS backups/snapshots after the waiting window.
  lifecycle {
    prevent_destroy = true
  }
}

resource "aws_kms_alias" "rds" {
  name          = "alias/${local.name_prefix}-rds"
  target_key_id = aws_kms_key.rds.key_id
}

# --------------------------------------------------
# KMS Key - Application Secrets
# --------------------------------------------------

resource "aws_kms_key" "secrets" {
  description             = "Encryption key for ${local.name_prefix} application secrets."
  enable_key_rotation     = true
  deletion_window_in_days = 30
  is_enabled              = true
  key_usage               = "ENCRYPT_DECRYPT"

  tags = {
    Name      = "${local.name_prefix}-secrets-key"
    DataClass = "Secrets"
  }

  # Destroying a CMK permanently invalidates encrypted Secrets Manager values after the waiting window.
  lifecycle {
    prevent_destroy = true
  }
}

resource "aws_kms_alias" "secrets" {
  name          = "alias/${local.name_prefix}-secrets"
  target_key_id = aws_kms_key.secrets.key_id
}
