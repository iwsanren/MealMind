# Shared by up.ps1, run.ps1 and down.ps1. Only ASCII in these files: Windows PowerShell 5.1 reads them as ANSI.
$ErrorActionPreference = 'Stop'
$projectRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$infra = Join-Path $projectRoot 'infra'
$settingsFile = Join-Path $infra 'terraform.tfvars'
$secretsPath = '/mealmind/prod'

foreach ($tool in 'aws', 'terraform') {
    if (-not (Get-Command $tool -ErrorAction SilentlyContinue)) { throw "$tool is not installed, or not in PATH." }
}

# One value from terraform.tfvars, so that Terraform and these scripts always use the same account and region.
function Get-Setting([string]$name) {
    if (-not (Test-Path $settingsFile)) { throw 'Nothing is set up yet. Run deploy\aws\up.ps1 first.' }
    foreach ($line in Get-Content $settingsFile) {
        if ($line -match "^\s*$name\s*=\s*""([^""]*)""") { return $Matches[1] }
    }
    throw "$name is missing in $settingsFile"
}

# Runs the AWS CLI with the account and region of the project, and stops the script when it fails.
function Invoke-Aws {
    $output = aws @args --profile (Get-Setting 'aws_profile') --region (Get-Setting 'aws_region') --output text
    if ($LASTEXITCODE -ne 0) { throw "aws $($args[0]) $($args[1]) failed (see the message above)." }
    $output
}

function Invoke-Terraform {
    terraform "-chdir=$infra" @args
    if ($LASTEXITCODE -ne 0) { throw "terraform $($args[0]) did not finish (see above)." }
}

# Opens the AWS sign-in page when there is no valid session.
function Confirm-SignedIn {
    $awsProfile = Get-Setting 'aws_profile'
    aws sts get-caller-identity --profile $awsProfile --region (Get-Setting 'aws_region') --output text --query Account | Out-Null
    if ($LASTEXITCODE -ne 0) {
        Write-Host "Not signed in to AWS. Opening the sign-in page for the profile '$awsProfile' ..."
        # Start-Process gives it the real console; a program inside a function may get a pipe, which hides questions.
        Start-Process aws -ArgumentList 'login', '--profile', $awsProfile -NoNewWindow -Wait
        Invoke-Aws sts get-caller-identity --query Account | Out-Null
    }
}

# Runs "mealmind <command>" on the server, without SSH, and prints what it wrote. Returns nothing; stops on an error.
function Invoke-OnServer([string]$command) {
    # The command becomes part of a shell line on the server.
    if ($command -notmatch '^[a-z0-9 -]+$') { throw 'Only small letters, digits, spaces and "-" are allowed.' }
    $instance = Invoke-Terraform output -raw instance_id
    $id = Invoke-Aws ssm send-command --instance-ids $instance --document-name AWS-RunShellScript `
        --parameters "commands=/usr/local/bin/mealmind $command" --query Command.CommandId
    do {
        Start-Sleep -Seconds 5
        $status = Invoke-Aws ssm list-commands --command-id $id --query 'Commands[0].Status'
    } while ($status -in 'Pending', 'InProgress', 'Cancelling')
    foreach ($part in 'StandardOutputContent', 'StandardErrorContent') {
        $text = Invoke-Aws ssm get-command-invocation --command-id $id --instance-id $instance --query $part
        if ($text) { $text | Out-Host }
    }
    if ($status -ne 'Success') { throw "'mealmind $command' ended with the status $status." }
}
