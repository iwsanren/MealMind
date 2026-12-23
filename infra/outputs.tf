output "url" {
  value = "https://${var.domain}"
}

output "instance_id" {
  value = aws_instance.app.id
}

output "backup_bucket" {
  value = aws_s3_bucket.backups.bucket
}

output "shell_in_browser" {
  description = "A shell on the server in the AWS console (Session Manager)."
  value       = "https://${var.aws_region}.console.aws.amazon.com/systems-manager/session-manager/${aws_instance.app.id}?region=${var.aws_region}"
}
