# Application EC2 Launch Template
resource "aws_launch_template" "app" {
  name_prefix = "${local.name_prefix}-app-"

  image_id      = "ami-03104fb5221da4a51"
  instance_type = "t3a.medium"

  update_default_version = true

  iam_instance_profile {
    name = aws_iam_instance_profile.app.name
  }

  network_interfaces {
    associate_public_ip_address = false
    security_groups             = [aws_security_group.app.id]
    delete_on_termination       = true
  }

  block_device_mappings {
    device_name = "/dev/xvda"

    ebs {
      volume_size           = 20
      volume_type           = "gp3"
      encrypted             = true
      delete_on_termination = true
    }
  }

  metadata_options {
    http_endpoint               = "enabled"
    http_tokens                 = "required"
    http_put_response_hop_limit = 1
  }

  credit_specification {
    cpu_credits = "standard"
  }

  user_data = base64encode(templatefile(
    "${path.module}/templates/app-user-data.sh",
    {
      aws_region          = var.aws_region
      artifact_bucket     = aws_s3_bucket.deployment_artifacts.id
      release_sha         = var.app_release_sha
      image_tag           = var.app_image_tag
      artifact_version_id = var.app_artifact_version_id
      artifact_sha256     = var.app_artifact_sha256
      ecr_registry        = "${var.aws_account_id}.dkr.ecr.${var.aws_region}.amazonaws.com"
    }
  ))

  tag_specifications {
    resource_type = "instance"

    tags = {
      Name = "${local.name_prefix}-app"
      Role = "application"
    }
  }

  tag_specifications {
    resource_type = "volume"

    tags = {
      Name = "${local.name_prefix}-app-volume"
    }
  }

  tags = {
    Name = "${local.name_prefix}-app-lt"
  }
}

# Application Auto Scaling Group
resource "aws_autoscaling_group" "app" {
  name = "${local.name_prefix}-app-asg"

  min_size         = 2
  desired_capacity = 2
  max_size         = 2

  vpc_zone_identifier = [
    for subnet in aws_subnet.app : subnet.id
  ]

  launch_template {
    id      = aws_launch_template.app.id
    version = tostring(var.app_launch_template_version)
  }

  target_group_arns = [
    aws_lb_target_group.app.arn
  ]

  health_check_type         = "EC2"
  health_check_grace_period = 900

  wait_for_capacity_timeout = "10m"

  tag {
    key                 = "Name"
    value               = "${local.name_prefix}-app"
    propagate_at_launch = true
  }

  depends_on = [
    aws_route.app_nat,
    aws_vpc_endpoint.s3,
    aws_iam_role_policy_attachment.app_ssm,
    aws_iam_role_policy.app_ecr_pull,
    aws_iam_role_policy.app_db_secret,
    aws_iam_role_policy.app_jwt_secret,
    aws_iam_role_policy.app_artifacts_read,
    aws_s3_bucket_policy.deployment_artifacts
  ]
}