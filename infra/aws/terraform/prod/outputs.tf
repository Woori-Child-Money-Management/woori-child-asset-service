output "vpc_id" {
  description = "VPC ID"
  value       = aws_vpc.main.id
}

output "vpc_cidr" {
  description = "VPC CIDR"
  value       = aws_vpc.main.cidr_block
}

output "public_subnet_ids" {
  description = "Public subnet IDs"
  value = {
    for key, subnet in aws_subnet.public :
    key => subnet.id
  }
}

output "app_subnet_ids" {
  description = "Private application subnet IDs"
  value = {
    for key, subnet in aws_subnet.app :
    key => subnet.id
  }
}

output "db_subnet_ids" {
  description = "Private database subnet IDs"
  value = {
    for key, subnet in aws_subnet.db :
    key => subnet.id
  }
}

output "internet_gateway_id" {
  description = "Internet Gateway ID"
  value       = aws_internet_gateway.main.id
}

output "alb_security_group_id" {
  description = "ALB security group ID"
  value       = aws_security_group.alb.id
}

output "app_security_group_id" {
  description = "Application security group ID"
  value       = aws_security_group.app.id
}

output "db_security_group_id" {
  description = "Database security group ID"
  value       = aws_security_group.db.id
}

output "ec2_iam_role_name" {
  description = "EC2 IAM role name"
  value       = aws_iam_role.ec2.name
}

output "ec2_instance_profile_name" {
  description = "EC2 instance profile name"
  value       = aws_iam_instance_profile.ec2.name
}

output "ecr_repository_urls" {
  description = "ECR repository URLs"

  value = {
    for key, repository in aws_ecr_repository.services :
    key => repository.repository_url
  }
}

output "s3_vpc_endpoint_id" {
  description = "S3 Gateway VPC Endpoint ID"
  value       = aws_vpc_endpoint.s3.id
}

output "rds_endpoint" {
  description = "RDS MySQL endpoint"
  value       = aws_db_instance.main.endpoint
}

output "rds_address" {
  description = "RDS MySQL hostname"
  value       = aws_db_instance.main.address
}

output "rds_port" {
  description = "RDS MySQL port"
  value       = aws_db_instance.main.port
}

output "rds_master_secret_arn" {
  description = "RDS master credentials secret ARN"
  value       = aws_db_instance.main.master_user_secret[0].secret_arn
}
output "app_launch_template_id" {
  description = "Application launch template ID"
  value       = aws_launch_template.app.id
}

output "app_asg_name" {
  description = "Application Auto Scaling Group name"
  value       = aws_autoscaling_group.app.name
}

output "ai_security_group_id" {
  description = "AI server security group ID"
  value       = aws_security_group.ai.id
}

output "deployment_artifacts_bucket" {
  description = "S3 bucket for application deployment artifacts"
  value       = aws_s3_bucket.deployment_artifacts.id
}

output "deployment_artifacts_bucket_arn" {
  description = "ARN of application deployment artifacts bucket"
  value       = aws_s3_bucket.deployment_artifacts.arn
}

output "alb_dns_name" {
  description = "Application Load Balancer DNS name"
  value       = aws_lb.app.dns_name
}

output "alb_arn" {
  description = "Application Load Balancer ARN"
  value       = aws_lb.app.arn
}

output "app_target_group_arn" {
  description = "Application target group ARN"
  value       = aws_lb_target_group.app.arn
}