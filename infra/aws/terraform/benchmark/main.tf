# Amazon Linux 2023 AMI
data "aws_ssm_parameter" "al2023" {
  name = "/aws/service/ami-amazon-linux-latest/al2023-ami-kernel-default-x86_64"
}

# Benchmark Security Group
resource "aws_security_group" "benchmark" {
  name        = "cmm-benchmark-sg"
  description = "Security group for Ollama benchmark"
  vpc_id      = var.vpc_id

  tags = {
    Name = "cmm-benchmark-sg"
  }
}

# Outbound HTTPS
resource "aws_vpc_security_group_egress_rule" "https" {
  security_group_id = aws_security_group.benchmark.id

  description = "Allow HTTPS for SSM and model downloads"
  cidr_ipv4   = "0.0.0.0/0"
  ip_protocol = "tcp"
  from_port   = 443
  to_port     = 443
}

# Benchmark EC2
resource "aws_instance" "benchmark" {
  ami           = data.aws_ssm_parameter.al2023.value
  instance_type = var.instance_type

  subnet_id                   = var.public_subnet_id
  associate_public_ip_address = true

  vpc_security_group_ids = [
    aws_security_group.benchmark.id
  ]

  iam_instance_profile = var.instance_profile_name

  metadata_options {
    http_endpoint               = "enabled"
    http_tokens                 = "required"
    http_put_response_hop_limit = 1
  }

  root_block_device {
    volume_type           = "gp3"
    volume_size           = var.root_volume_size
    encrypted             = true
    delete_on_termination = true
  }

  tags = {
    Name = "cmm-benchmark-ollama"
  }

  lifecycle {
    prevent_destroy = true

    ignore_changes = [
      ami,
      associate_public_ip_address
    ]
  }
}