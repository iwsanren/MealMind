data "aws_ssm_parameter" "ubuntu" {
  name = "/aws/service/canonical/ubuntu/server/24.04/stable/current/amd64/hvm/ebs-gp3/ami-id"
}

resource "aws_instance" "app" {
  ami                    = nonsensitive(data.aws_ssm_parameter.ubuntu.value)
  instance_type          = var.instance_type
  subnet_id              = aws_subnet.public.id
  vpc_security_group_ids = [aws_security_group.web.id]
  iam_instance_profile   = aws_iam_instance_profile.instance.name

  # IMDSv2 only, and a hop limit of 1: the containers cannot reach the AWS credentials of the server.
  metadata_options {
    http_endpoint               = "enabled"
    http_tokens                 = "required"
    http_put_response_hop_limit = 1
  }

  root_block_device {
    volume_type           = "gp3"
    volume_size           = var.root_volume_gb
    encrypted             = true
    delete_on_termination = true
  }

  user_data = templatefile("${path.module}/user_data.sh.tftpl", {
    region        = var.aws_region
    domain        = var.domain
    backup_bucket = aws_s3_bucket.backups.bucket
    repository    = var.repository_url
    branch        = var.repository_branch
  })

  tags = { Name = "mealmind-prod" }

  # The database is on the disk of the server. A newer Ubuntu image or an edited first-boot script must not replace it
  # on the next apply. To replace it on purpose, after a backup: terraform apply -replace=aws_instance.app
  lifecycle {
    ignore_changes = [ami, user_data]
  }

  # The first boot reads the secrets and needs the internet.
  depends_on = [aws_route_table_association.public, aws_iam_role_policy.instance]
}
