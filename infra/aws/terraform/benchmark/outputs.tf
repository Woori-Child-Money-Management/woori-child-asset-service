output "instance_id" {
  description = "Benchmark EC2 instance ID"
  value       = aws_instance.benchmark.id
}

output "instance_type" {
  description = "Benchmark EC2 instance type"
  value       = aws_instance.benchmark.instance_type
}

output "private_ip" {
  description = "Benchmark private IPv4 address"
  value       = aws_instance.benchmark.private_ip
}

output "public_ip" {
  description = "Benchmark public IPv4 address"
  value       = aws_instance.benchmark.public_ip
}

output "security_group_id" {
  description = "Benchmark security group ID"
  value       = aws_security_group.benchmark.id
}