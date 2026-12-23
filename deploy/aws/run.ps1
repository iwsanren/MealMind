# Runs a command of deploy/aws/server/mealmind.sh on the server, for example:
#
#   powershell -ExecutionPolicy Bypass -File deploy\aws\run.ps1 update      newest code from GitHub
#   powershell -ExecutionPolicy Bypass -File deploy\aws\run.ps1 status      also: spend, backup, start, logs backend
#
# "restore" asks a question, so it works only in the shell in the browser (terraform -chdir=infra output).
param([Parameter(Mandatory, ValueFromRemainingArguments)][string[]]$Command)
. (Join-Path $PSScriptRoot 'common.ps1')

Confirm-SignedIn
Invoke-OnServer ($Command -join ' ')
