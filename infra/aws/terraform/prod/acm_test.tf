# Test domain ACM certificate
resource "aws_acm_certificate" "test" {
  domain_name       = "test.mykidfirstwon.store"
  validation_method = "DNS"
  key_algorithm     = "RSA_2048"

  lifecycle {
    create_before_destroy = true
  }

  tags = {
    Name = "${local.name_prefix}-test-certificate"
  }
}

# Test certificate validation
resource "aws_acm_certificate_validation" "test" {
  certificate_arn = aws_acm_certificate.test.arn

  validation_record_fqdns = [
    for dvo in aws_acm_certificate.test.domain_validation_options :
    dvo.resource_record_name
  ]
}

# Attach test certificate to existing HTTPS listener
resource "aws_lb_listener_certificate" "test" {
  listener_arn    = aws_lb_listener.https.arn
  certificate_arn = aws_acm_certificate_validation.test.certificate_arn
}

# Test certificate ARN
output "test_acm_certificate_arn" {
  description = "ACM certificate ARN for test domain"
  value       = aws_acm_certificate.test.arn
}

# DNS records for Cloudflare validation
output "test_acm_dns_validation_records" {
  description = "DNS records required to validate test certificate"

  value = [
    for dvo in aws_acm_certificate.test.domain_validation_options : {
      domain = dvo.domain_name
      name   = dvo.resource_record_name
      type   = dvo.resource_record_type
      value  = dvo.resource_record_value
    }
  ]
}