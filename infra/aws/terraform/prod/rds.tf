# RDS DB Subnet Group
resource "aws_db_subnet_group" "main" {
  name = "${local.name_prefix}-db-subnet-group"

  subnet_ids = [
    for subnet in aws_subnet.db : subnet.id
  ]

  tags = {
    Name = "${local.name_prefix}-db-subnet-group"
  }
}

# RDS MySQL
resource "aws_db_instance" "main" {
  identifier = "${local.name_prefix}-mysql"

  engine         = "mysql"
  engine_version = "8.4.13"
  instance_class = "db.t4g.small"

  allocated_storage = 20
  storage_type      = "gp3"
  storage_encrypted = true

  db_name  = "woori_child_asset"
  username = "cmm_admin"

  manage_master_user_password = true

  port                   = 3306
  publicly_accessible    = false
  multi_az               = true
  db_subnet_group_name   = aws_db_subnet_group.main.name
  vpc_security_group_ids = [aws_security_group.db.id]

  backup_retention_period = 7
  copy_tags_to_snapshot   = true

  auto_minor_version_upgrade = true
  deletion_protection        = true
  skip_final_snapshot        = false
  final_snapshot_identifier  = "${local.name_prefix}-mysql-final"

  tags = {
    Name = "${local.name_prefix}-mysql"
  }
}