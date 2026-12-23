# Downloads a last backup, then deletes everything Terraform created: the server, the disk with the database, and the
# backup bucket. After that nothing costs money any more.
#
#   powershell -ExecutionPolicy Bypass -File deploy\aws\down.ps1
#   powershell -ExecutionPolicy Bypass -File deploy\aws\down.ps1 -SkipBackup    when the server never worked
#
# Terraform shows the list and starts only after you type yes. The two secrets stay in AWS (free) for the next up.ps1.
param([switch]$SkipBackup)
. (Join-Path $PSScriptRoot 'common.ps1')

Confirm-SignedIn
if (-not $SkipBackup) {
    Invoke-OnServer 'backup'
    $bucket = Invoke-Terraform output -raw backup_bucket
    $newest = Invoke-Aws s3api list-objects-v2 --bucket $bucket --prefix backups/ --query 'sort_by(Contents, &LastModified)[-1].Key'
    $target = Join-Path $projectRoot $newest
    New-Item -ItemType Directory -Force (Split-Path $target) | Out-Null
    Invoke-Aws s3 cp "s3://$bucket/$newest" $target --only-show-errors
    if (-not (Test-Path $target) -or (Get-Item $target).Length -eq 0) { throw 'The backup was not downloaded. Nothing was deleted.' }
    Write-Host "Backup saved: $target"
}
# Not through Invoke-Terraform: the question of Terraform needs the real console.
terraform "-chdir=$infra" destroy
if ($LASTEXITCODE -ne 0) { throw 'Not everything was deleted. Run this script again with -SkipBackup.' }
