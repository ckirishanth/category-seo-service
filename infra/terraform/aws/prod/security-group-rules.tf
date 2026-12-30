
# Standalone aws_vpc_security_group_*_rule resources avoid circular dependencies
# between security groups and prevent full inline-rule replacement on updates.

# ------------------------------------------------------------
# ALB ingress: public HTTP and HTTPS
# ------------------------------------------------------------

resource "aws_vpc_security_group_ingress_rule" "alb_http" {
  security_group_id = aws_security_group.alb.id
  description       = "Allow public HTTP for HTTPS redirection."

  cidr_ipv4   = "0.0.0.0/0"
  ip_protocol = "tcp"
  from_port   = 80
  to_port     = 80
}

resource "aws_vpc_security_group_ingress_rule" "alb_https" {
  security_group_id = aws_security_group.alb.id
  description       = "Allow public HTTPS traffic."

  cidr_ipv4   = "0.0.0.0/0"
  ip_protocol = "tcp"
  from_port   = 443
  to_port     = 443
}

# ------------------------------------------------------------
# ALB egress: application and management health-check ports
# ------------------------------------------------------------

resource "aws_vpc_security_group_egress_rule" "alb_to_ecs_application" {
  security_group_id            = aws_security_group.alb.id
  referenced_security_group_id = aws_security_group.ecs.id
  description                  = "Forward application traffic to ECS."

  ip_protocol = "tcp"
  from_port   = 8080
  to_port     = 8080
}

resource "aws_vpc_security_group_egress_rule" "alb_to_ecs_health" {
  security_group_id            = aws_security_group.alb.id
  referenced_security_group_id = aws_security_group.ecs.id
  description                  = "Access ECS readiness health endpoint."

  ip_protocol = "tcp"
  from_port   = 8081
  to_port     = 8081
}

# ------------------------------------------------------------
# ECS ingress: only the ALB may reach application containers
# ------------------------------------------------------------

resource "aws_vpc_security_group_ingress_rule" "ecs_application" {
  security_group_id            = aws_security_group.ecs.id
  referenced_security_group_id = aws_security_group.alb.id
  description                  = "Allow application traffic from the ALB."

  ip_protocol = "tcp"
  from_port   = 8080
  to_port     = 8080
}

resource "aws_vpc_security_group_ingress_rule" "ecs_health" {
  security_group_id            = aws_security_group.ecs.id
  referenced_security_group_id = aws_security_group.alb.id
  description                  = "Allow ALB readiness health checks."

  ip_protocol = "tcp"
  from_port   = 8081
  to_port     = 8081
}

# ------------------------------------------------------------
# ECS egress: database, Kafka and HTTPS
# ------------------------------------------------------------

resource "aws_vpc_security_group_egress_rule" "ecs_to_rds" {
  security_group_id            = aws_security_group.ecs.id
  referenced_security_group_id = aws_security_group.rds.id
  description                  = "Allow PostgreSQL connections."

  ip_protocol = "tcp"
  from_port   = 5432
  to_port     = 5432
}

resource "aws_vpc_security_group_egress_rule" "ecs_to_msk" {
  security_group_id            = aws_security_group.ecs.id
  referenced_security_group_id = aws_security_group.msk.id
  description                  = "Allow Kafka IAM TLS connections."

  ip_protocol = "tcp"
  from_port   = 9098
  to_port     = 9098
}

resource "aws_vpc_security_group_egress_rule" "ecs_https" {
  security_group_id = aws_security_group.ecs.id
  description       = "Allow outbound HTTPS to AWS endpoints and external APIs."

  cidr_ipv4   = "0.0.0.0/0"
  ip_protocol = "tcp"
  from_port   = 443
  to_port     = 443
}

# ------------------------------------------------------------
# RDS ingress: PostgreSQL only from ECS
# ------------------------------------------------------------

resource "aws_vpc_security_group_ingress_rule" "rds_from_ecs" {
  security_group_id            = aws_security_group.rds.id
  referenced_security_group_id = aws_security_group.ecs.id
  description                  = "Allow PostgreSQL access from ECS tasks."

  ip_protocol = "tcp"
  from_port   = 5432
  to_port     = 5432
}

# ------------------------------------------------------------
# MSK ingress: IAM-authenticated Kafka from ECS
# ------------------------------------------------------------

resource "aws_vpc_security_group_ingress_rule" "msk_from_ecs" {
  security_group_id            = aws_security_group.msk.id
  referenced_security_group_id = aws_security_group.ecs.id
  description                  = "Allow Kafka IAM TLS connections from ECS."

  ip_protocol = "tcp"
  from_port   = 9098
  to_port     = 9098
}

# ------------------------------------------------------------
# Interface VPC endpoints: HTTPS only from ECS
# ------------------------------------------------------------

resource "aws_vpc_security_group_ingress_rule" "vpc_endpoints_from_ecs" {
  security_group_id            = aws_security_group.vpc_endpoints.id
  referenced_security_group_id = aws_security_group.ecs.id
  description                  = "Allow ECS tasks to access interface endpoints."

  ip_protocol = "tcp"
  from_port   = 443
  to_port     = 443
}
