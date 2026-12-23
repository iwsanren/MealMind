# No secret is a Terraform variable, because variables end up in the state file as plain text. The DuckDNS token and
# the OpenAI key go straight into SSM Parameter Store (deploy/aws/up.ps1); the server makes its own database passwords.

variable "aws_region" {
  description = "Region of the server. Some new AWS accounts offer only a few regions."
  type        = string
}

variable "aws_profile" {
  description = "Local AWS CLI profile (aws login --profile ...)."
  type        = string
}

variable "domain" {
  description = "The DuckDNS name of the site. It is read at the first boot only: a new name needs a new server."
  type        = string

  validation {
    condition     = can(regex("^[a-z0-9]([a-z0-9-]*[a-z0-9])?\\.duckdns\\.org$", var.domain))
    error_message = "domain must look like mealmind-app.duckdns.org (lower case, without https://)."
  }
}

variable "alert_email" {
  description = "Receives the budget alerts."
  type        = string

  validation {
    condition     = can(regex("^[^@ ]+@[^@ ]+$", var.alert_email))
    error_message = "alert_email must be an e-mail address."
  }
}

variable "instance_type" {
  description = "2 GiB runs the site; the swap space of the first boot helps while the images are built."
  type        = string
  default     = "t3.small"
}

variable "root_volume_gb" {
  description = "Size of the encrypted disk: system, images, database and 4 GiB of swap."
  type        = number
  default     = 20
}

variable "budget_limit_usd" {
  description = "Monthly budget of the whole AWS account. Alerts count the real cost, before credits."
  type        = number
  default     = 10
}

variable "repository_url" {
  description = "Public Git repository the server gets the code from."
  type        = string
  default     = "https://github.com/iwsanren/MealMind.git"
}

variable "repository_branch" {
  description = "Branch the server runs."
  type        = string
  default     = "main"
}
