resource "aws_security_group" "ai" {
  name        = "${local.name_prefix}-ai-sg"
  description = "Security group for private Ollama server"
  vpc_id      = aws_vpc.main.id

  tags = {
    Name = "${local.name_prefix}-ai-sg"
  }
}

resource "aws_vpc_security_group_ingress_rule" "ai_from_app" {
  security_group_id            = aws_security_group.ai.id
  referenced_security_group_id = aws_security_group.app.id

  description = "Allow Ollama API from application servers"
  ip_protocol = "tcp"
  from_port   = 11434
  to_port     = 11434
}

resource "aws_vpc_security_group_egress_rule" "app_to_ai" {
  security_group_id            = aws_security_group.app.id
  referenced_security_group_id = aws_security_group.ai.id

  description = "Allow application servers to access Ollama"
  ip_protocol = "tcp"
  from_port   = 11434
  to_port     = 11434
}

resource "aws_vpc_security_group_egress_rule" "ai_https" {
  security_group_id = aws_security_group.ai.id

  description = "Allow HTTPS for SSM and model downloads"
  cidr_ipv4   = "0.0.0.0/0"
  ip_protocol = "tcp"
  from_port   = 443
  to_port     = 443
}