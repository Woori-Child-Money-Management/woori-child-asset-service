locals {
  name_prefix = "${var.project_name}-${var.environment}"

  vpc_cidr = "10.0.0.0/16"

  public_subnets = {
    a = {
      az   = "ap-northeast-2a"
      cidr = "10.0.1.0/24"
    }
    c = {
      az   = "ap-northeast-2c"
      cidr = "10.0.2.0/24"
    }
  }

  app_subnets = {
    a = {
      az   = "ap-northeast-2a"
      cidr = "10.0.11.0/24"
    }
    c = {
      az   = "ap-northeast-2c"
      cidr = "10.0.12.0/24"
    }
  }

  db_subnets = {
    a = {
      az   = "ap-northeast-2a"
      cidr = "10.0.21.0/24"
    }
    c = {
      az   = "ap-northeast-2c"
      cidr = "10.0.22.0/24"
    }
  }
}