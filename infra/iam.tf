# What the server itself may do in AWS. The managed policy AmazonSSMManagedInstanceCore is not used on purpose: it
# allows reading every parameter of the account, also those of other projects.

data "aws_caller_identity" "current" {}

locals {
  parameters_arn = "arn:aws:ssm:${var.aws_region}:${data.aws_caller_identity.current.account_id}:parameter/mealmind/prod"

  instance_policy = {
    Version = "2012-10-17"
    Statement = [
      # What the SSM agent needs for Session Manager and Run Command; these actions accept no narrower resource.
      {
        Sid    = "RemoteShell"
        Effect = "Allow"
        Action = [
          "ssm:UpdateInstanceInformation",
          "ssmmessages:CreateControlChannel",
          "ssmmessages:CreateDataChannel",
          "ssmmessages:OpenControlChannel",
          "ssmmessages:OpenDataChannel",
          "ec2messages:AcknowledgeMessage",
          "ec2messages:DeleteMessage",
          "ec2messages:FailMessage",
          "ec2messages:GetEndpoint",
          "ec2messages:GetMessages",
          "ec2messages:SendReply",
        ]
        Resource = "*"
      },
      # SecureString values are encrypted with the AWS-managed key aws/ssm, which needs no extra permission here.
      {
        Sid      = "ReadOwnSecrets"
        Effect   = "Allow"
        Action   = "ssm:GetParameters"
        Resource = "${local.parameters_arn}/*"
      },
      {
        Sid      = "ListBackups"
        Effect   = "Allow"
        Action   = "s3:ListBucket"
        Resource = aws_s3_bucket.backups.arn
      },
      {
        Sid      = "WriteAndReadBackups"
        Effect   = "Allow"
        Action   = ["s3:PutObject", "s3:GetObject"]
        Resource = "${aws_s3_bucket.backups.arn}/backups/*"
      },
    ]
  }
}

resource "aws_iam_role" "instance" {
  name = "mealmind-prod-instance"
  assume_role_policy = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Effect    = "Allow"
      Action    = "sts:AssumeRole"
      Principal = { Service = "ec2.amazonaws.com" }
    }]
  })
}

resource "aws_iam_role_policy" "instance" {
  name   = "mealmind-prod-instance"
  role   = aws_iam_role.instance.id
  policy = jsonencode(local.instance_policy)
}

resource "aws_iam_instance_profile" "instance" {
  name = "mealmind-prod-instance"
  role = aws_iam_role.instance.name
}
