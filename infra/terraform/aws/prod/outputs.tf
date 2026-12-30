
output "vpc_id" {
  description = "Main VPC ID."
  value       = aws_vpc.main.id
}

output "availability_zones" {
  description = "Selected Availability Zones."
  value       = local.azs
}

output "public_subnet_ids" {
  description = "Public subnet IDs for the ALB."
  value       = aws_subnet.public[*].id
}

output "app_subnet_ids" {
  description = "Private application subnet IDs for ECS."
  value       = aws_subnet.app[*].id
}

output "data_subnet_ids" {
  description = "Private data subnet IDs for RDS and MSK."
  value       = aws_subnet.data[*].id
}

output "ecr_repository_url" {
  description = "Private ECR repository URL."
  value       = aws_ecr_repository.application.repository_url
}

output "ecr_repository_arn" {
  description = "Private ECR repository ARN."
  value       = aws_ecr_repository.application.arn
}


output "ecs_execution_role_arn" {
  description = "ECS task execution role ARN."
  value       = aws_iam_role.ecs_execution.arn
}

output "ecs_task_role_arn" {
  description = "ECS application task role ARN."
  value       = aws_iam_role.ecs_task.arn
}


output "sitemap_bucket_name" {
  description = "Private S3 bucket for generated sitemaps."
  value       = aws_s3_bucket.sitemaps.bucket
}

output "sitemap_bucket_arn" {
  description = "Sitemap bucket ARN."
  value       = aws_s3_bucket.sitemaps.arn
}

output "rds_kms_key_arn" {
  description = "KMS key ARN for RDS encryption."
  value       = aws_kms_key.rds.arn
}

output "secrets_kms_key_arn" {
  description = "KMS key ARN for application secrets."
  value       = aws_kms_key.secrets.arn
}

output "ecs_cluster_name" {
  description = "ECS cluster name."
  value       = aws_ecs_cluster.main.name
}

output "ecs_cluster_arn" {
  description = "ECS cluster ARN."
  value       = aws_ecs_cluster.main.arn
}

output "ecs_task_definition_arn" {
  description = "ECS task definition ARN."
  value       = aws_ecs_task_definition.application.arn
}

output "application_log_group" {
  description = "CloudWatch application log group."
  value       = aws_cloudwatch_log_group.application.name
}


output "alb_dns_name" {
  description = "Public DNS name of the Application Load Balancer."
  value       = aws_lb.application.dns_name
}

output "alb_zone_id" {
  description = "Route 53 hosted zone ID associated with the ALB."
  value       = aws_lb.application.zone_id
}

output "alb_target_group_arn" {
  description = "Target group ARN used by the ECS service."
  value       = aws_lb_target_group.application.arn
}


output "ecs_service_name" {
  description = "ECS service name."
  value       = aws_ecs_service.application.name
}

output "ecs_service_arn" {
  description = "ECS service ARN."
  value       = aws_ecs_service.application.id
}

output "ecs_autoscaling_min_capacity" {
  description = "Minimum number of ECS tasks."
  value       = aws_appautoscaling_target.ecs.min_capacity
}

output "ecs_autoscaling_max_capacity" {
  description = "Maximum number of ECS tasks."
  value       = aws_appautoscaling_target.ecs.max_capacity
}


output "msk_cluster_arn" {
  description = "Amazon MSK cluster ARN."
  value       = aws_msk_cluster.main.arn
}

output "msk_cluster_name" {
  description = "Amazon MSK cluster name."
  value       = aws_msk_cluster.main.cluster_name
}

output "msk_bootstrap_brokers_iam" {
  description = "TLS bootstrap brokers using IAM authentication."
  value       = aws_msk_cluster.main.bootstrap_brokers_sasl_iam
}

output "cloudfront_distribution_id" {
  description = "CloudFront distribution ID for sitemap delivery."
  value       = aws_cloudfront_distribution.sitemaps.id
}

output "cloudfront_domain_name" {
  description = "Public CloudFront domain for sitemap delivery."
  value       = aws_cloudfront_distribution.sitemaps.domain_name
}

output "sitemap_public_base_url" {
  description = "Base HTTPS URL for public sitemap delivery."
  value       = "https://${aws_cloudfront_distribution.sitemaps.domain_name}"
}


output "cloudwatch_dashboard_name" {
  description = "Application operations dashboard."
  value       = aws_cloudwatch_dashboard.application.dashboard_name
}

output "operations_sns_topic_arn" {
  description = "SNS topic for operational alerts."
  value       = aws_sns_topic.operations.arn
}


output "vpc_interface_endpoint_ids" {
  description = "Interface VPC endpoint IDs."
  value = {
    for service, endpoint in aws_vpc_endpoint.interface :
    service => endpoint.id
  }
}

output "vpc_s3_gateway_endpoint_id" {
  description = "S3 Gateway VPC endpoint ID."
  value       = aws_vpc_endpoint.s3.id
}


output "vpc_flow_logs_log_group" {
  description = "CloudWatch log group receiving VPC Flow Logs."
  value       = aws_cloudwatch_log_group.vpc_flow_logs.name
}

output "vpc_flow_log_id" {
  description = "VPC Flow Log resource ID."
  value       = aws_flow_log.main.id
}




