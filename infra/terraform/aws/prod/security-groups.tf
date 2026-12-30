
resource "aws_security_group" "alb" {
  name        = "${local.name_prefix}-alb"
  description = "Security group for the public Application Load Balancer."
  vpc_id      = aws_vpc.main.id

  tags = {
    Name = "${local.name_prefix}-alb"
  }
}

resource "aws_security_group" "ecs" {
  name        = "${local.name_prefix}-ecs"
  description = "Security group for ECS application tasks."
  vpc_id      = aws_vpc.main.id

  tags = {
    Name = "${local.name_prefix}-ecs"
  }
}

resource "aws_security_group" "rds" {
  name        = "${local.name_prefix}-rds"
  description = "Security group for the PostgreSQL database."
  vpc_id      = aws_vpc.main.id

  tags = {
    Name = "${local.name_prefix}-rds"
  }
}

resource "aws_security_group" "msk" {
  name        = "${local.name_prefix}-msk"
  description = "Security group for the MSK Kafka cluster."
  vpc_id      = aws_vpc.main.id

  tags = {
    Name = "${local.name_prefix}-msk"
  }
}

resource "aws_security_group" "vpc_endpoints" {
  name        = "${local.name_prefix}-vpc-endpoints"
  description = "Security group for interface VPC endpoints."
  vpc_id      = aws_vpc.main.id

  tags = {
    Name = "${local.name_prefix}-vpc-endpoints"
  }
}
