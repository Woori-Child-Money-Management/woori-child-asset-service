# Application deployment artifact bucket
resource "aws_s3_bucket" "deployment_artifacts" {
  bucket        = "${local.name_prefix}-artifacts-${var.aws_account_id}-${var.aws_region}"
  force_destroy = false

  lifecycle {
    prevent_destroy = true
  }

  tags = {
    Name    = "${local.name_prefix}-artifacts"
    Purpose = "ApplicationDeployment"
  }
}

# Block all public access
resource "aws_s3_bucket_public_access_block" "deployment_artifacts" {
  bucket = aws_s3_bucket.deployment_artifacts.id

  block_public_acls       = true
  block_public_policy     = true
  ignore_public_acls      = true
  restrict_public_buckets = true
}

# Disable ACL-based access management
resource "aws_s3_bucket_ownership_controls" "deployment_artifacts" {
  bucket = aws_s3_bucket.deployment_artifacts.id

  rule {
    object_ownership = "BucketOwnerEnforced"
  }
}

# Preserve deployment artifact versions
resource "aws_s3_bucket_versioning" "deployment_artifacts" {
  bucket = aws_s3_bucket.deployment_artifacts.id

  versioning_configuration {
    status = "Enabled"
  }
}

# Encrypt deployment artifacts at rest
resource "aws_s3_bucket_server_side_encryption_configuration" "deployment_artifacts" {
  bucket = aws_s3_bucket.deployment_artifacts.id

  rule {
    apply_server_side_encryption_by_default {
      sse_algorithm = "AES256"
    }
  }
}

# Require HTTPS for S3 access
resource "aws_s3_bucket_policy" "deployment_artifacts" {
  bucket = aws_s3_bucket.deployment_artifacts.id

  policy = jsonencode({
    Version = "2012-10-17"

    Statement = [
      {
        Sid       = "RequireImmutableReleaseCreation"
        Effect    = "Deny"
        Principal = "*"
        Action    = "s3:PutObject"
        Resource  = "${aws_s3_bucket.deployment_artifacts.arn}/releases/*"
        Condition = { Null = { "s3:if-none-match" = "true" } }
      },
      {
        Sid       = "RequireCurrentCompareAndSwap"
        Effect    = "Deny"
        Principal = "*"
        Action    = "s3:PutObject"
        Resource  = "${aws_s3_bucket.deployment_artifacts.arn}/state/current.json"
        Condition = { Null = { "s3:if-match" = "true" } }
      },
      {
        Sid       = "RequireConditionalJournalWrites"
        Effect    = "Deny"
        Principal = "*"
        Action    = "s3:PutObject"
        Resource  = "${aws_s3_bucket.deployment_artifacts.arn}/state/pending.json"
        Condition = { Null = { "s3:if-match" = "true", "s3:if-none-match" = "true" } }
      },
      {
        Sid       = "DenyInsecureTransport"
        Effect    = "Deny"
        Principal = "*"
        Action    = "s3:*"

        Resource = [
          aws_s3_bucket.deployment_artifacts.arn,
          "${aws_s3_bucket.deployment_artifacts.arn}/*"
        ]

        Condition = {
          Bool = {
            "aws:SecureTransport" = "false"
          }
        }
      }
    ]
  })

  depends_on = [
    aws_s3_bucket_public_access_block.deployment_artifacts
  ]
}
