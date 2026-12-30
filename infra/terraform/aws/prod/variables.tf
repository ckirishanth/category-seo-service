
variable "aws_region" {
  description = "AWS deployment region"
  type        = string
  default     = "eu-central-1"
}

variable "environment" {
  description = "Deployment environment"
  type        = string
  default     = "prod"
}

variable "project_name" {
  description = "Project identifier"
  type        = string
  default     = "category-seo"
}

variable "team" {
  description = "Owning team"
  type        = string
  default     = "seo-platform"
}

variable "shop_base_url" {
  description = "Canonical shop URL"
  type        = string
}

variable "vpc_cidr" {
  description = "CIDR range for the VPC."
  type        = string
  default     = "10.20.0.0/16"
}

variable "az_count" {
  description = "Number of Availability Zones."
  type        = number
  default     = 3

  validation {
    condition     = var.az_count == 3
    error_message = "This reference architecture uses exactly three Availability Zones."
  }
}

variable "postgres_engine_version" {
  description = "PostgreSQL major version. Pin a supported minor version before deployment."
  type        = string
  default     = "17"
}

variable "db_instance_class" {
  description = "RDS instance class; final sizing must be based on workload testing."
  type        = string
  default     = "db.r6g.large"
}


variable "container_image" {
  description = "Full immutable ECR image URI, including its release tag or digest."
  type        = string

  validation {
    condition     = length(trimspace(var.container_image)) > 0
    error_message = "container_image must contain a valid image reference."
  }
}


variable "acm_certificate_arn" {
  description = "ARN of an ACM certificate in the same region as the ALB."
  type        = string

  validation {
    condition     = can(regex("^arn:[^:]+:acm:", var.acm_certificate_arn))
    error_message = "acm_certificate_arn must be an ACM certificate ARN."
  }
}


variable "kafka_version" {
  description = "Amazon MSK Kafka engine version."
  type        = string
  default     = "3.8.0"
}

variable "kafka_instance_type" {
  description = "EC2 instance type used by each MSK broker."
  type        = string
  default     = "kafka.m5.large"
}


variable "alarm_email" {
  description = "Optional email address for CloudWatch alarm notifications."
  type        = string
  default     = null

  validation {
    condition = (
      var.alarm_email == null ||
      can(regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$", var.alarm_email))
    )
    error_message = "alarm_email must be a valid email address or null."
  }
}


