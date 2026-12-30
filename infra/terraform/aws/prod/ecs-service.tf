
resource "aws_ecs_service" "application" {
  name            = "${local.name_prefix}-service"
  cluster         = aws_ecs_cluster.main.id
  task_definition = aws_ecs_task_definition.application.arn

  desired_count = 2

  # Fargate manages the underlying compute.
  capacity_provider_strategy {
    capacity_provider = "FARGATE"
    weight            = 1
  }

  # Run tasks in private subnets without public IP addresses.
  network_configuration {
    subnets          = aws_subnet.app[*].id
    security_groups  = [aws_security_group.ecs.id]
    assign_public_ip = false
  }

  # Register the application container with the ALB.
  load_balancer {
    target_group_arn = aws_lb_target_group.application.arn
    container_name   = "catalog-seo-service"
    container_port   = 8080
  }

  # Allow the application time to start before health checks
  # determine whether the task is healthy.
  health_check_grace_period_seconds = 120

  # Zero-downtime rolling deploy: new tasks must pass ALB readiness before old tasks drain.
  deployment_minimum_healthy_percent = 100
  deployment_maximum_percent         = 200

  # Automatically roll back deployments whose tasks fail health checks during rollout.
  deployment_circuit_breaker {
    enable   = true
    rollback = true
  }

  enable_ecs_managed_tags = true
  propagate_tags          = "SERVICE"

  # Prevents Terraform from resetting task count managed by Application Auto Scaling.
  lifecycle {
    ignore_changes = [desired_count]
  }

  tags = {
    Name = "${local.name_prefix}-service"
  }

  depends_on = [
    aws_lb_listener.https
  ]
}
