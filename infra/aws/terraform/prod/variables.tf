variable "aws_region" {
  description = "AWS deployment region"
  type        = string
  default     = "ap-northeast-2"
}

variable "project_name" {
  description = "Project resource prefix"
  type        = string
  default     = "cmm"
}

variable "environment" {
  description = "Deployment environment"
  type        = string
  default     = "prod"
}

variable "aws_account_id" {
  description = "Expected AWS account ID"
  type        = string

  validation {
    condition     = can(regex("^[0-9]{12}$", var.aws_account_id))
    error_message = "AWS account ID must contain 12 digits."
  }
}