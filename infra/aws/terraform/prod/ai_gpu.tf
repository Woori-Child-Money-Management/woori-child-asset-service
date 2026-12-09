# Option A: private AWS GPU EC2 running Ollama.
#
# Reuses the existing AI security group (security-ai.tf): ingress 11434 only from the APP SG,
# egress 443 for SSM and model download. Private APP subnet, no public IP, SSM-only access.
# Enabled 2026-12-09 by user decision; set aws_ai_gpu_enabled=false to remove (hourly-billed g4dn).

variable "aws_ai_gpu_enabled" {
  description = "Create the private GPU EC2 that serves Ollama (Option A). Hourly billed while running."
  type        = bool
  default     = true
}

variable "aws_ai_gpu_instance_type" {
  description = "GPU instance type for Ollama."
  type        = string
  default     = "g4dn.xlarge"

  validation {
    condition     = can(regex("^(g4dn|g5|g6)\\.", var.aws_ai_gpu_instance_type))
    error_message = "Only NVIDIA G-family instance types are supported."
  }
}

variable "aws_ai_gpu_subnet_key" {
  description = "Which private APP subnet (a or c) hosts the GPU instance."
  type        = string
  default     = "a"

  validation {
    condition     = contains(["a", "c"], var.aws_ai_gpu_subnet_key)
    error_message = "Subnet key must be a or c."
  }
}

variable "aws_ai_gpu_model" {
  description = "Ollama model pulled at bootstrap. Must match OLLAMA_MODEL on the backend."
  type        = string
  default     = "qwen3.5:9b-q4_K_M"

  validation {
    condition     = can(regex("^[a-z0-9._-]+(:[A-Za-z0-9._-]+)?$", var.aws_ai_gpu_model))
    error_message = "Model must be an Ollama model reference such as name:tag."
  }
}

variable "aws_ai_gpu_num_parallel" {
  description = "OLLAMA_NUM_PARALLEL. Kept at 1 until baseline Agent verification is done."
  type        = number
  default     = 1

  validation {
    condition     = contains([1, 2, 4], var.aws_ai_gpu_num_parallel)
    error_message = "Parallel inference must be 1, 2 or 4."
  }
}

variable "aws_ai_gpu_root_volume_size" {
  description = "Root EBS size in GiB (AMI minimum is 75)."
  type        = number
  default     = 100
}

locals {
  # Pinned Ollama release; checksum taken from the release's sha256sum.txt.
  ollama_version    = "v0.40.21"
  ollama_sha256     = "cd138f8e33433ad7d5c227859e7dc04f6333e69fb1ad1729da5d972602064d7b"
  aws_ai_gpu_create = var.aws_ai_gpu_enabled ? 1 : 0
}

data "aws_ssm_parameter" "gpu_ami" {
  count = local.aws_ai_gpu_create
  name  = "/aws/service/deeplearning/ami/x86_64/base-oss-nvidia-driver-gpu-amazon-linux-2023/latest/ami-id"
}

resource "aws_iam_role" "ai" {
  count = local.aws_ai_gpu_create
  name  = "${local.name_prefix}-ai-role"

  assume_role_policy = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Effect    = "Allow"
      Principal = { Service = "ec2.amazonaws.com" }
      Action    = "sts:AssumeRole"
    }]
  })

  tags = {
    Name = "${local.name_prefix}-ai-role"
  }
}

# SSM only: no Secrets Manager, ECR or S3 access is needed by the inference server.
resource "aws_iam_role_policy_attachment" "ai_ssm" {
  count      = local.aws_ai_gpu_create
  role       = aws_iam_role.ai[0].name
  policy_arn = "arn:aws:iam::aws:policy/AmazonSSMManagedInstanceCore"
}

resource "aws_iam_instance_profile" "ai" {
  count = local.aws_ai_gpu_create
  name  = "${local.name_prefix}-ai-profile"
  role  = aws_iam_role.ai[0].name
}

resource "aws_instance" "ai" {
  count = local.aws_ai_gpu_create

  ami           = data.aws_ssm_parameter.gpu_ami[0].value
  instance_type = var.aws_ai_gpu_instance_type

  subnet_id                   = aws_subnet.app[var.aws_ai_gpu_subnet_key].id
  associate_public_ip_address = false
  vpc_security_group_ids      = [aws_security_group.ai.id]
  iam_instance_profile        = aws_iam_instance_profile.ai[0].name

  metadata_options {
    http_endpoint               = "enabled"
    http_tokens                 = "required"
    http_put_response_hop_limit = 1
  }

  root_block_device {
    volume_type           = "gp3"
    volume_size           = var.aws_ai_gpu_root_volume_size
    encrypted             = true
    delete_on_termination = true
  }

  user_data_base64 = base64gzip(templatefile("${path.module}/templates/ai-user-data.sh", {
    ollama_version      = local.ollama_version
    ollama_sha256       = local.ollama_sha256
    ollama_model        = var.aws_ai_gpu_model
    ollama_num_parallel = var.aws_ai_gpu_num_parallel
  }))

  tags = {
    Name = "${local.name_prefix}-ai-ollama"
    Role = "inference"
  }

  volume_tags = {
    Name = "${local.name_prefix}-ai-volume"
  }

  lifecycle {
    # A newer DLAMI must not silently replace a running inference server.
    # Bootstrap runs only at creation: template edits apply to new instances; apply the
    # same change to the running one through SSM (see docs) instead of a stop/start.
    ignore_changes = [ami, user_data_base64]
  }
}

output "aws_ai_ollama_base_url" {
  description = "Backend OLLAMA_BASE_URL for Option A (null when disabled)."
  value       = var.aws_ai_gpu_enabled ? "http://${aws_instance.ai[0].private_ip}:11434" : null
}
