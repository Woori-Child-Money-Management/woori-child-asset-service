# The controller never edits Terraform state, IAM, secrets, EC2 or launch templates.
resource "aws_iam_role" "github_deploy" {
  name                 = "${local.name_prefix}-github-deploy-role"
  max_session_duration = 7200
  assume_role_policy = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Effect    = "Allow"
      Principal = { Federated = aws_iam_openid_connect_provider.github.arn }
      Action    = "sts:AssumeRoleWithWebIdentity"
      Condition = {
        StringEquals = {
          "token.actions.githubusercontent.com:aud" = "sts.amazonaws.com"
          "token.actions.githubusercontent.com:sub" = "${local.github_oidc_subject_prefix}:environment:production"
        }
      }
    }]
  })
}

resource "aws_ssm_document" "app_release" {
  name            = "${local.name_prefix}-app-release"
  document_type   = "Command"
  document_format = "JSON"
  content = jsonencode({
    schemaVersion = "2.2"
    description   = "Apply or inspect a validated, version-pinned CMM release. No arbitrary shell input."
    parameters = {
      Mode = {
        type              = "String"
        allowedValues     = ["inspect", "inspect-db", "apply"]
        interpolationType = "ENV_VAR"
      }
      ManifestKey = {
        type              = "String"
        allowedPattern    = "^(state/current\\.json|releases/[a-f0-9]{40}/release\\.json)$"
        interpolationType = "ENV_VAR"
      }
      ManifestVersion = {
        type = "String"
        # SSM's regexp engine rejects repeat counts above 1000. The runtime
        # independently enforces the S3 version length limit of 1024 bytes.
        allowedPattern    = "^[A-Za-z0-9._-]+$"
        interpolationType = "ENV_VAR"
      }
    }
    mainSteps = [{
      action = "aws:runShellScript"
      name   = "Release"
      inputs = {
        timeoutSeconds = "1500"
        runCommand = [
          "#!/bin/bash",
          "set -Eeuo pipefail",
          "umask 077",
          "work=$(mktemp -d /tmp/cmm-ssm.XXXXXX)",
          "trap 'rm -rf -- \"$work\"' EXIT",
          "cat > \"$work/release_protocol.py\" <<'CMM_PROTOCOL'\n${file("${path.module}/../../deploy/release_protocol.py")}\nCMM_PROTOCOL",
          "cat > \"$work/release-runtime.py\" <<'CMM_RUNTIME'\n${file("${path.module}/../../deploy/release-runtime.py")}\nCMM_RUNTIME",
          "cat > \"$work/DbHistory.java\" <<'CMM_DB'\n${file("${path.module}/../../deploy/DbHistory.java")}\nCMM_DB",
          "python3 \"$work/release-runtime.py\" \"$SSM_Mode\" --key \"$SSM_ManifestKey\" --version \"$SSM_ManifestVersion\""
        ]
      }
    }]
  })
}

resource "aws_iam_role_policy" "github_deploy" {
  name = "${local.name_prefix}-github-deploy-policy"
  role = aws_iam_role.github_deploy.id
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      {
        Sid      = "OnlyReleaseDocument"
        Effect   = "Allow"
        Action   = "ssm:SendCommand"
        Resource = "arn:aws:ssm:${var.aws_region}:${var.aws_account_id}:document/${aws_ssm_document.app_release.name}"
      },
      {
        Sid      = "OnlyAppAsgInstances"
        Effect   = "Allow"
        Action   = "ssm:SendCommand"
        Resource = "arn:aws:ec2:${var.aws_region}:${var.aws_account_id}:instance/*"
        Condition = { StringEquals = {
          "ssm:resourceTag/aws:autoscaling:groupName" = aws_autoscaling_group.app.name
          "ssm:resourceTag/Role"                      = "application"
        } }
      },
      {
        # These read/control APIs do not support resource-level authorization.
        Sid      = "ReadInventoryAndCommandResults"
        Effect   = "Allow"
        Action   = ["autoscaling:DescribeAutoScalingGroups", "ssm:GetCommandInvocation", "ssm:CancelCommand"]
        Resource = "*"
      },
      {
        Sid      = "TemporaryHealthProcessControl"
        Effect   = "Allow"
        Action   = ["autoscaling:SuspendProcesses", "autoscaling:ResumeProcesses"]
        Resource = aws_autoscaling_group.app.arn
      },
      {
        Sid      = "OnlyAppTargetGroup"
        Effect   = "Allow"
        Action   = ["elasticloadbalancing:RegisterTargets", "elasticloadbalancing:DeregisterTargets"]
        Resource = aws_lb_target_group.app.arn
      },
      {
        Sid      = "TargetHealthRead"
        Effect   = "Allow"
        Action   = "elasticloadbalancing:DescribeTargetHealth"
        Resource = "*" # DescribeTargetHealth has no resource type in IAM.
      },
      {
        Sid      = "VerifyReleaseImages"
        Effect   = "Allow"
        Action   = "ecr:DescribeImages"
        Resource = [for service in ["backend", "frontend", "mock-finance"] : aws_ecr_repository.services[service].arn]
      },
      {
        # Missing pending.json must return 404, while real AccessDenied is fatal.
        Sid      = "DistinguishMissingJournal"
        Effect   = "Allow"
        Action   = "s3:ListBucket"
        Resource = aws_s3_bucket.deployment_artifacts.arn
      },
      {
        Sid    = "ReadReleasesAndJournal"
        Effect = "Allow"
        Action = ["s3:GetObject", "s3:GetObjectVersion"]
        Resource = [
          "${aws_s3_bucket.deployment_artifacts.arn}/releases/*",
          "${aws_s3_bucket.deployment_artifacts.arn}/state/current.json",
          "${aws_s3_bucket.deployment_artifacts.arn}/state/pending.json"
        ]
      },
      {
        Sid    = "ConditionalReleaseStateUpdates"
        Effect = "Allow"
        Action = "s3:PutObject"
        Resource = [
          "${aws_s3_bucket.deployment_artifacts.arn}/state/current.json",
          "${aws_s3_bucket.deployment_artifacts.arn}/state/pending.json"
        ]
      }
    ]
  })
}

output "github_deploy_role_arn" {
  value = aws_iam_role.github_deploy.arn
}

output "app_release_document_version" {
  value = aws_ssm_document.app_release.latest_version
}
