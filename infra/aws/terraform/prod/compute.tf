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

  user_data = filebase64(
    "${path.module}/templates/app-user-data.sh"
  )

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
    version = tostring(aws_launch_template.app.latest_version)
  }

  health_check_type         = "EC2"
  health_check_grace_period = 300

  wait_for_capacity_timeout = "10m"

  tag {
    key                 = "Name"
    value               = "${local.name_prefix}-app"
    propagate_at_launch = true
  }

  depends_on = [
    aws_route.app_nat,
    aws_iam_role_policy_attachment.ssm,
    aws_iam_role_policy.ecr_pull,
    aws_iam_role_policy.app_db_secret
  ]
}