
locals {
  common_tags = {
    Project     = var.project_name
    Team        = var.team
    Environment = var.environment
    ManagedBy   = "Terraform"
  }
  name_prefix = "${var.project_name}-${var.environment}"
}
