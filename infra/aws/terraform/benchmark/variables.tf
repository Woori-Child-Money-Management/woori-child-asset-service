variable "aws_region" {
  description = "AWS region"
  type        = string
  default     = "ap-northeast-2"
}

variable "aws_account_id" {
  description = "Expected AWS account ID"
  type        = string

  validation {
    condition     = can(regex("^[0-9]{12}$", var.aws_account_id))
    error_message = "AWS account ID must contain 12 digits."
  }
}

variable "vpc_id" {
  description = "Existing VPC ID"
  type        = string
}

variable "public_subnet_id" {
  description = "Existing public subnet ID"
  type        = string
}

variable "instance_profile_name" {
  description = "Existing EC2 instance profile"
  type        = string
}

variable "instance_type" {
  description = "Benchmark EC2 instance type"
  type        = string
  default     = "m5a.xlarge"

  validation {
    condition = contains(
      ["m5a.xlarge", "m5a.2xlarge", "c8i.2xlarge"],
      var.instance_type
    )

    error_message = "Only approved benchmark instance types are allowed."
  }
}

variable "root_volume_size" {
  description = "Root EBS volume size in GiB"
  type        = number
  default     = 40
}