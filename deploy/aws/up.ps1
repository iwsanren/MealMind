# Puts MealMind on AWS, or applies changed Terraform files to the server that is there. Running it again is safe.
#
#   powershell -ExecutionPolicy Bypass -File deploy\aws\up.ps1
#   powershell -ExecutionPolicy Bypass -File deploy\aws\up.ps1 -NewSecrets      asks for the two secrets again
#
# Terraform shows what it will create and starts only after you type yes. From then on AWS costs money or credits,
# until deploy\aws\down.ps1.
param([switch]$NewSecrets)
. (Join-Path $PSScriptRoot 'common.ps1')

function Read-Matching([string]$question, [string]$pattern, [string]$default) {
    while ($true) {
        $hint = if ($default) { " [$default]" } else { '' }
        $value = (Read-Host "$question$hint").Trim()
        if (-not $value) { $value = $default }
        if ($value -match $pattern) { return $value }
        Write-Host 'That does not look right. Please try again.'
    }
}

function Read-Hidden([string]$question) {
    $secure = Read-Host $question -AsSecureString
    (New-Object System.Net.NetworkCredential('', $secure)).Password.Trim()
}

# Finds a wrong name or token now, and not after the server was built. It writes a TXT record, so the address of a
# running site stays as it is.
function Confirm-DuckDns([string]$token) {
    $subdomain = (Get-Setting 'domain') -replace '\.duckdns\.org$', ''
    $answer = Invoke-RestMethod "https://www.duckdns.org/update?domains=$subdomain&token=$token&txt=mealmind" -TimeoutSec 20
    if ($answer -ne 'OK') { throw "DuckDNS does not accept this token for $subdomain. Is the name in your account?" }
}

# 1. Settings, only the first time
if (-not (Test-Path $settingsFile)) {
    Write-Host 'First run: four settings. They are saved in infra\terraform.tfvars, which is not committed.'
    $lines = @(
        "aws_profile = ""$(Read-Matching 'AWS profile' '^[A-Za-z0-9_-]+$' 'careplan')"""
        "aws_region  = ""$(Read-Matching 'AWS region' '^[a-z]{2}-[a-z]+-\d$' 'eu-north-1')"""
        "domain      = ""$(Read-Matching 'Your DuckDNS name' '^[a-z0-9]([a-z0-9-]*[a-z0-9])?\.duckdns\.org$' 'mealmind-app.duckdns.org')"""
        "alert_email = ""$(Read-Matching 'E-mail address for the cost alerts' '^[^@\s"]+@[^@\s"]+$' '')"""
    )
    [System.IO.File]::WriteAllLines($settingsFile, $lines)
}

# 2. AWS account
Confirm-SignedIn

# 3. Secrets: from here straight into the encrypted parameter store of AWS. Terraform never sees them.
$stored = @((Invoke-Aws ssm get-parameters-by-path --path $secretsPath `
    --query 'Parameters[].Name') -split '\s+')
foreach ($secret in @(
    @{ Name = 'DUCKDNS_TOKEN'; Question = 'DuckDNS token (hidden)'; Pattern = '^[0-9a-f-]{36}$' }
    @{ Name = 'OPENAI_API_KEY'; Question = 'OpenAI API key (hidden; just Enter = no AI, only rules)'; Pattern = '^(sk-[A-Za-z0-9_-]+)?$' }
)) {
    $name = "$secretsPath/$($secret.Name)"
    if ($name -in $stored -and -not $NewSecrets) {
        Write-Host "$($secret.Name): already stored"
        continue
    }
    do {
        $value = Read-Hidden $secret.Question
        $valid = $value -cmatch $secret.Pattern
        if (-not $valid) { Write-Host 'That does not look right. Please try again.' }
    } until ($valid)
    if ($secret.Name -eq 'DUCKDNS_TOKEN') { Confirm-DuckDns $value }
    if ($value) {
        Invoke-Aws ssm put-parameter --name $name --type SecureString --overwrite --value $value | Out-Null
        Write-Host "$($secret.Name): stored"
    }
}
$value = $null

# 4. The server
Invoke-Terraform init -input=false
# Not through Invoke-Terraform: the question of Terraform needs the real console.
terraform "-chdir=$infra" apply
if ($LASTEXITCODE -ne 0) { throw 'Terraform did not finish (see above). Nothing else was done.' }
$url = Invoke-Terraform output -raw url

# 5. Wait for the first boot: it installs Docker and builds the images
Write-Host "Waiting for $url (the first time the server builds everything, which takes several minutes) ..."
$deadline = (Get-Date).AddMinutes(40)
while ((curl.exe --silent --max-time 10 --output NUL --write-out '%{http_code}' "$url/api/v1/meals/public") -ne '200') {
    if ((Get-Date) -gt $deadline) {
        Write-Host 'The site does not answer. Open this page and look at the log: sudo tail -n 50 /var/log/cloud-init-output.log'
        Invoke-Terraform output -raw shell_in_browser
        exit 1
    }
    Start-Sleep -Seconds 15
}

# 6. Check it from the outside. The script needs the bash that comes with Git.
$bash = $null
$folder = (Get-Command git -ErrorAction SilentlyContinue).Source
while ($folder -and -not $bash) {
    $folder = Split-Path $folder
    if ($folder -and (Test-Path "$folder\bin\bash.exe")) { $bash = "$folder\bin\bash.exe" }
}
if ($bash) {
    & $bash (Join-Path $projectRoot 'deploy\smoke-test.sh') $url --ports
    if ($LASTEXITCODE -ne 0) { throw 'The site is up, but a check failed (see FAIL above).' }
} else {
    Write-Host 'Git Bash was not found, so deploy/smoke-test.sh was not run.'
}
Write-Host "`nReady: $url"
if ($NewSecrets) { Write-Host 'To use a new OpenAI key on a running server: deploy\aws\run.ps1 start' }
