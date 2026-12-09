# Option B: on-premise GPU Ollama reached through the Pinggy-fronted Bastion SSH tunnel.
#
# Only one outbound rule is added: APP servers -> Bastion SSH endpoint (/32 + single port).
# No inbound rule, no public IP, no subnet change. The Ollama API itself is never exposed;
# it is reached only through the SSH local forward inside the ollama-tunnel sidecar.
#
# The Pinggy endpoint is NOT guaranteed to keep the same IP or port. The CIDR is set by
# hand after an operator verifies the new address (DNS lookup + host key check). It is
# deliberately not derived from a DNS data source at plan time.

variable "onprem_ai_tunnel_enabled" {
  description = "Allow APP servers to open the SSH tunnel to the on-premise Ollama Bastion."
  type        = bool
  default     = true
}

variable "onprem_ai_bastion_cidr" {
  description = "Verified IPv4 address of the Bastion SSH endpoint, as a single /32."
  type        = string
  default     = "172.105.114.192/32"

  validation {
    condition = (
      can(cidrhost(var.onprem_ai_bastion_cidr, 0)) &&
      endswith(var.onprem_ai_bastion_cidr, "/32") &&
      !strcontains(var.onprem_ai_bastion_cidr, ":")
    )
    error_message = "Bastion CIDR must be a single IPv4 address (/32). Opening wider ranges is not allowed."
  }
}

variable "onprem_ai_bastion_port" {
  description = "TCP port of the Bastion SSH endpoint."
  type        = number
  default     = 23798

  validation {
    condition = (
      var.onprem_ai_bastion_port >= 1 && var.onprem_ai_bastion_port <= 65535 &&
      floor(var.onprem_ai_bastion_port) == var.onprem_ai_bastion_port &&
      !contains([443, 3306, 11434], var.onprem_ai_bastion_port)
    )
    error_message = "Bastion port must be a single TCP port and must not overlap existing APP egress ports."
  }
}

resource "aws_vpc_security_group_egress_rule" "app_to_onprem_bastion" {
  count = var.onprem_ai_tunnel_enabled ? 1 : 0

  security_group_id = aws_security_group.app.id
  description       = "Allow SSH tunnel to on-premise Ollama via Bastion"

  cidr_ipv4   = var.onprem_ai_bastion_cidr
  ip_protocol = "tcp"
  from_port   = var.onprem_ai_bastion_port
  to_port     = var.onprem_ai_bastion_port

  tags = {
    Name = "${local.name_prefix}-app-to-onprem-bastion"
  }
}
