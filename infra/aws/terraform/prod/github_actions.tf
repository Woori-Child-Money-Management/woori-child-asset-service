# GitHub Actions OIDC Provider
locals {
  # Read from the repository's OIDC customization API and confirmed by CloudTrail.
  # Immutable subject IDs bind trust to this repository, including after renames.
  github_oidc_subject_prefix = "repo:Woori-Child-Money-Management@360947439/woori-child-asset-service@1471264460"
}

resource "aws_iam_openid_connect_provider" "github" {
  url = "https://token.actions.githubusercontent.com"

  client_id_list = [
    "sts.amazonaws.com"
  ]

  tags = {
    Name = "${local.name_prefix}-github-oidc"
  }
}

# GitHub Actions Build Role
resource "aws_iam_role" "github_build" {
  name                 = "${local.name_prefix}-github-build-role"
  max_session_duration = 3600

  assume_role_policy = jsonencode({
    Version = "2012-10-17"

    Statement = [
      {
        Effect = "Allow"

        Principal = {
          Federated = aws_iam_openid_connect_provider.github.arn
        }

        Action = "sts:AssumeRoleWithWebIdentity"

        Condition = {
          StringEquals = {
            "token.actions.githubusercontent.com:aud" = "sts.amazonaws.com"
            "token.actions.githubusercontent.com:sub" = "${local.github_oidc_subject_prefix}:ref:refs/heads/main"
          }
        }
      }
    ]
  })

  tags = {
    Name = "${local.name_prefix}-github-build-role"
  }
}

# GitHub Actions Build Permissions
resource "aws_iam_role_policy" "github_build" {
  name = "${local.name_prefix}-github-build-policy"
  role = aws_iam_role.github_build.name

  policy = jsonencode({
    Version = "2012-10-17"

    Statement = [
      {
        Sid      = "ECRAuthentication"
        Effect   = "Allow"
        Action   = ["ecr:GetAuthorizationToken"]
        Resource = "*"
      },
      {
        Sid    = "ECRImageBuildAndPush"
        Effect = "Allow"

        Action = [
          "ecr:BatchCheckLayerAvailability",
          "ecr:BatchGetImage",
          "ecr:GetDownloadUrlForLayer",
          "ecr:DescribeImages",
          "ecr:InitiateLayerUpload",
          "ecr:UploadLayerPart",
          "ecr:CompleteLayerUpload",
          "ecr:PutImage"
        ]

        Resource = [
          for service in ["backend", "frontend", "mock-finance"] :
          aws_ecr_repository.services[service].arn
        ]
      },
      {
        Sid    = "ReleaseArtifacts"
        Effect = "Allow"

        Action = [
          "s3:PutObject",
          "s3:GetObject",
          "s3:GetObjectVersion",
          "s3:AbortMultipartUpload"
        ]

        Resource = "${aws_s3_bucket.deployment_artifacts.arn}/releases/*"
      },
      {
        # S3 returns AccessDenied for a missing GetObject without ListBucket.
        # Optional candidate reads must distinguish absence from authorization
        # failure. This bucket holds deployment files, not Terraform/DB state.
        Sid      = "DistinguishMissingReleaseObjects"
        Effect   = "Allow"
        Action   = ["s3:ListBucket"]
        Resource = aws_s3_bucket.deployment_artifacts.arn
      },
      {
        Sid    = "ReadCurrentRelease"
        Effect = "Allow"

        Action = [
          "s3:GetObject"
        ]

        Resource = "${aws_s3_bucket.deployment_artifacts.arn}/state/current.json"
      }
    ]
  })
}

# GitHub Actions Build Role Output
output "github_build_role_arn" {
  description = "IAM Role ARN for GitHub Actions image builds"
  value       = aws_iam_role.github_build.arn
}
