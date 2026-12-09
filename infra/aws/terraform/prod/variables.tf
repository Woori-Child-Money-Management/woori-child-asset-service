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

variable "app_release_sha" {
  description = "Legacy baseline metadata; bootstrap reads state/current.json. Retained for local tfvars compatibility."
  type        = string
  default     = null

  validation {
    condition     = var.app_release_sha == null ? true : can(regex("^[a-f0-9]{40}$", var.app_release_sha))
    error_message = "Release SHA must be a 40-character Git commit SHA."
  }
}

variable "app_image_tag" {
  description = "Legacy baseline image tag; not used by the new bootstrap."
  type        = string
  default     = null

  validation {
    condition     = var.app_image_tag == null ? true : can(regex("^[a-f0-9]{40}$", var.app_image_tag))
    error_message = "Image tag must be a 40-character Git commit SHA."
  }
}

variable "app_artifact_version_id" {
  description = "Legacy baseline S3 version; not used by the new bootstrap."
  type        = string
  default     = null

  validation {
    condition     = var.app_artifact_version_id == null ? true : length(trimspace(var.app_artifact_version_id)) > 0
    error_message = "Artifact version ID must not be empty."
  }
}

variable "app_artifact_sha256" {
  description = "Legacy baseline checksum; not used by the new bootstrap."
  type        = string
  default     = null

  validation {
    condition     = var.app_artifact_sha256 == null ? true : can(regex("^[a-f0-9]{64}$", var.app_artifact_sha256))
    error_message = "Artifact SHA256 must contain 64 hexadecimal characters."
  }
}

variable "app_launch_template_version" {
  description = "Legacy LT version; Terraform owns ASG latest_version without instance refresh."
  type        = number
  default     = null

  validation {
    condition = var.app_launch_template_version == null ? true : (
      var.app_launch_template_version >= 1 &&
      floor(var.app_launch_template_version) == var.app_launch_template_version
    )
    error_message = "Launch template version must be a positive integer."
  }
}
