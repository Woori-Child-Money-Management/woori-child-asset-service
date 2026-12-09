# Public ACM Certificate
resource "aws_acm_certificate" "app" {
  domain_name       = "mykidfirstwon.store"
  validation_method = "DNS"
  key_algorithm     = "RSA_2048"

  lifecycle {
    create_before_destroy = true
  }

  tags = {
    Name = "${local.name_prefix}-certificate"
  }
}

# ACM Certificate Validation
resource "aws_acm_certificate_validation" "app" {
  certificate_arn = aws_acm_certificate.app.arn

  validation_record_fqdns = [
    for dvo in aws_acm_certificate.app.domain_validation_options :
    dvo.resource_record_name
  ]
}

# ACM Certificate ARN
output "acm_certificate_arn" {
  description = "ACM certificate ARN"
  value       = aws_acm_certificate.app.arn
}

# DNS Validation Records
output "acm_dns_validation_records" {
  description = "DNS records for ACM certificate validation"

  value = [
    for dvo in aws_acm_certificate.app.domain_validation_options : {
      domain = dvo.domain_name
      name   = dvo.resource_record_name
      type   = dvo.resource_record_type
      value  = dvo.resource_record_value
    }
  ]
}