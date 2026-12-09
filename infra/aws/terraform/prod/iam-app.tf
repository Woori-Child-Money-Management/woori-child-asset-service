
# Application EC2 IAM Role
resource "aws_iam_role" "app" {
  name = "${local.name_prefix}-app-role"

  assume_role_policy = aws_iam_role.ec2.assume_role_policy

  tags = {
    Name = "${local.name_prefix}-app-role"
  }
}

# Application SSM permissions
resource "aws_iam_role_policy_attachment" "app_ssm" {
  role = aws_iam_role.app.name

  policy_arn = "arn:aws:iam::aws:policy/AmazonSSMManagedInstanceCore"
}

# Application ECR pull permissions
resource "aws_iam_role_policy" "app_ecr_pull" {
  name = "${local.name_prefix}-app-ecr-pull"
  role = aws_iam_role.app.name

  policy = aws_iam_role_policy.ecr_pull.policy
}

# Existing application database secret metadata
data "aws_secretsmanager_secret" "app_db" {
  name = "${local.project_secret_prefix}/db/app"
}

locals {
  project_secret_prefix = "cmm/prod"
}

# Application database secret read permissions
resource "aws_iam_role_policy" "app_db_secret" {
  name = "${local.name_prefix}-app-db-secret"
  role = aws_iam_role.app.name

  policy = jsonencode({
    Version = "2012-10-17"

    Statement = [
      {
        Sid      = "ReadApplicationDatabaseSecret"
        Effect   = "Allow"
        Action   = ["secretsmanager:GetSecretValue"]
        Resource = data.aws_secretsmanager_secret.app_db.arn
      }
    ]
  })
}

# Application EC2 Instance Profile
resource "aws_iam_instance_profile" "app" {
  name = "${local.name_prefix}-app-profile"

  role = aws_iam_role.app.name
}



# Shared application JWT secret metadata
data "aws_secretsmanager_secret" "app_jwt" {
  name = "${local.project_secret_prefix}/auth/jwt"
}

# Application JWT secret read permissions
resource "aws_iam_role_policy" "app_jwt_secret" {
  name = "${local.name_prefix}-app-jwt-secret"
  role = aws_iam_role.app.name

  policy = jsonencode({
    Version = "2012-10-17"

    Statement = [
      {
        Sid      = "ReadApplicationJwtSecret"
        Effect   = "Allow"
        Action   = ["secretsmanager:GetSecretValue"]
        Resource = data.aws_secretsmanager_secret.app_jwt.arn
      }
    ]
  })
}

# Optional external LLM API key (LLM_PROVIDER=openai). Referenced by name pattern
# so this permission can be applied before the secret is created. The suffix is
# the six-character random part Secrets Manager appends to secret ARNs.
resource "aws_iam_role_policy" "app_openai_secret" {
  name = "${local.name_prefix}-app-openai-secret"
  role = aws_iam_role.app.name

  policy = jsonencode({
    Version = "2012-10-17"

    Statement = [
      {
        Sid      = "ReadApplicationOpenAiSecret"
        Effect   = "Allow"
        Action   = ["secretsmanager:GetSecretValue"]
        Resource = "arn:aws:secretsmanager:${var.aws_region}:${var.aws_account_id}:secret:${local.project_secret_prefix}/ai/openai-??????"
      }
    ]
  })
}

# Read-only access to application deployment artifacts
resource "aws_iam_role_policy" "app_artifacts_read" {
  name = "${local.name_prefix}-app-artifacts-read"
  role = aws_iam_role.app.name

  policy = jsonencode({
    Version = "2012-10-17"

    Statement = [
      {
        Sid    = "ReadDeploymentArtifacts"
        Effect = "Allow"

        Action = [
          "s3:GetObject",
          "s3:GetObjectVersion"
        ]

        Resource = [
          "${aws_s3_bucket.deployment_artifacts.arn}/releases/*",
          "${aws_s3_bucket.deployment_artifacts.arn}/state/current.json"
        ]
      }
    ]
  })
}
