terraform {
  backend "s3" {
    key          = "benchmark/terraform.tfstate"
    region       = "ap-northeast-2"
    encrypt      = true
    use_lockfile = true
  }
}