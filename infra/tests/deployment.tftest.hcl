# Runs without an AWS account and creates nothing:  terraform test
mock_provider "aws" {
  mock_data "aws_caller_identity" {
    defaults = { account_id = "123456789012" }
  }
  mock_data "aws_ec2_instance_type_offerings" {
    defaults = { locations = ["eu-north-1b", "eu-north-1a"] }
  }
  mock_data "aws_ssm_parameter" {
    defaults = { value = "ami-0123456789abcdef0" }
  }
  mock_resource "aws_s3_bucket" {
    defaults = { arn = "arn:aws:s3:::mealmind-backups-test" }
  }
}

variables {
  aws_region  = "eu-north-1"
  aws_profile = "nobody"
  domain      = "mealmind-app.duckdns.org"
  alert_email = "someone@example.com"
}

run "deployment" {
  assert {
    condition     = toset([for rule in aws_vpc_security_group_ingress_rule.web : rule.from_port]) == toset([80, 443])
    error_message = "Only ports 80 and 443 may be open."
  }
  assert {
    condition     = alltrue([for rule in aws_vpc_security_group_ingress_rule.web : rule.from_port == rule.to_port])
    error_message = "A rule must open one port, not a range."
  }
  assert {
    condition = (
      aws_instance.app.metadata_options[0].http_tokens == "required" &&
      aws_instance.app.metadata_options[0].http_put_response_hop_limit == 1
    )
    error_message = "The containers must not reach the AWS credentials of the server."
  }
  assert {
    condition     = aws_instance.app.root_block_device[0].encrypted
    error_message = "The disk holds the database and must be encrypted."
  }
  assert {
    condition = alltrue([
      for statement in jsondecode(aws_iam_role_policy.instance.policy).Statement :
      statement.Resource != "*" || statement.Sid == "RemoteShell"
    ])
    error_message = "Only the SSM agent's own actions may use the resource *."
  }
  assert {
    condition = one([
      for statement in jsondecode(aws_iam_role_policy.instance.policy).Statement :
      statement.Resource if statement.Sid == "ReadOwnSecrets"
    ]) == "arn:aws:ssm:eu-north-1:123456789012:parameter/mealmind/prod/*"
    error_message = "The server may read only its own secrets."
  }
  assert {
    condition = (
      aws_s3_bucket_public_access_block.backups.block_public_acls &&
      aws_s3_bucket_public_access_block.backups.block_public_policy &&
      aws_s3_bucket_public_access_block.backups.ignore_public_acls &&
      aws_s3_bucket_public_access_block.backups.restrict_public_buckets
    )
    error_message = "The backups contain personal data and must not be public."
  }
  assert {
    condition     = strcontains(aws_instance.app.user_data, "DOMAIN=mealmind-app.duckdns.org\n")
    error_message = "The first boot needs the domain, and Linux line endings."
  }
  assert {
    condition     = !strcontains(aws_instance.app.user_data, "\r")
    error_message = "Windows line endings would break the first-boot script."
  }
}

run "a_url_is_not_a_domain" {
  command = plan
  variables {
    domain = "https://mealmind-app.duckdns.org"
  }
  expect_failures = [var.domain]
}

run "another_provider_is_not_supported" {
  command = plan
  variables {
    domain = "mealmind.example.com"
  }
  expect_failures = [var.domain]
}

run "the_alerts_need_an_address" {
  command = plan
  variables {
    alert_email = "nobody"
  }
  expect_failures = [var.alert_email]
}
