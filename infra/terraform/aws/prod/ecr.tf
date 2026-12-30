
resource "aws_ecr_repository" "application" {
  name                 = "${local.name_prefix}-service"
  image_tag_mutability = "IMMUTABLE"

  image_scanning_configuration {
    scan_on_push = true
  }

  encryption_configuration {
    encryption_type = "AES256"
  }

  tags = {
    Name = "${local.name_prefix}-service"
  }
}
