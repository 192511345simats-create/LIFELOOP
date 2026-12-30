<#
.SYNOPSIS
  Safely provisions the dedicated `lifeloop` database and least-privilege
  `lifeloop_app` user on MySQL80 (127.0.0.1:3307) and writes a local gitignored .env.

.NOTES
  - Prompts for your MySQL80 root password locally (hidden input; never logged or stored).
  - Generates a 32-byte random password for `lifeloop_app` using a CSPRNG.
  - Does NOT modify or delete any existing MySQL instances or databases.
  - NEVER prints passwords to the terminal.
#>

$ErrorActionPreference = "Stop"

$mysqlExe = "C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe"
$dbHost = "127.0.0.1"
$dbPort = 3307
$dbName = "lifeloop"
$appUser = "lifeloop_app"
$rootDir = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
$envFile = Join-Path $rootDir ".env"

if (-not (Test-Path $mysqlExe)) {
    throw "MySQL 8.0 client not found at $mysqlExe"
}

Write-Host "LIFELOOP MySQL80 Provisioning ($dbHost`:$dbPort)" -ForegroundColor Cyan
Write-Host "This creates ONLY database '$dbName' and user '$appUser' with least privileges." -ForegroundColor Gray

# Generate cryptographically strong password for lifeloop_app (alphanumeric-safe for SQL & .properties)
$bytes = New-Object byte[] 32
$rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
$rng.GetBytes($bytes)
$rng.Dispose()
$appPass = [Convert]::ToBase64String($bytes).Replace('+','A').Replace('/','B').Replace('=','')

# Prompt locally for root password without echoing
$rootSec = Read-Host "Enter your MySQL80 root password (input hidden, not saved)" -AsSecureString
$bstr = [System.Runtime.InteropServices.Marshal]::SecureStringToBSTR($rootSec)
$rootPass = [System.Runtime.InteropServices.Marshal]::PtrToStringAuto($bstr)

try {
    $env:MYSQL_PWD = $rootPass

    $sql = @"
CREATE DATABASE IF NOT EXISTS ``$dbName`` CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE USER IF NOT EXISTS '$appUser'@'localhost' IDENTIFIED BY '$appPass';
CREATE USER IF NOT EXISTS '$appUser'@'127.0.0.1' IDENTIFIED BY '$appPass';
ALTER USER '$appUser'@'localhost' IDENTIFIED BY '$appPass';
ALTER USER '$appUser'@'127.0.0.1' IDENTIFIED BY '$appPass';
GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, INDEX, REFERENCES, DROP ON ``$dbName``.* TO '$appUser'@'localhost';
GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, INDEX, REFERENCES, DROP ON ``$dbName``.* TO '$appUser'@'127.0.0.1';
FLUSH PRIVILEGES;
"@

    $sql | & $mysqlExe --host=$dbHost --port=$dbPort --user=root --batch
    if ($LASTEXITCODE -ne 0) {
        throw "MySQL provisioning failed (exit code $LASTEXITCODE)."
    }

    # Verify least-privilege app connection
    $env:MYSQL_PWD = $appPass
    $check = & $mysqlExe --host=$dbHost --port=$dbPort --user=$appUser --database=$dbName --batch --skip-column-names -e "SELECT DATABASE();"
    if ($LASTEXITCODE -ne 0 -or $check.Trim() -ne $dbName) {
        throw "Verification failed for user '$appUser' on '$dbName'."
    }

    # Write local .env (gitignored)
    $pepperBytes = New-Object byte[] 32
    $docKeyBytes = New-Object byte[] 32
    $rng2 = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    $rng2.GetBytes($pepperBytes)
    $rng2.GetBytes($docKeyBytes)
    $rng2.Dispose()
    $vaultPepper = [Convert]::ToBase64String($pepperBytes)
    $docKey = [Convert]::ToBase64String($docKeyBytes)

    $envContent = @"
SERVER_PORT=8080
FRONTEND_ORIGIN=http://localhost:5173
SESSION_COOKIE_SECURE=false

DB_HOST=$dbHost
DB_PORT=$dbPort
DB_NAME=$dbName
DB_USERNAME=$appUser
DB_PASSWORD=$appPass

VAULT_MASTER_PEPPER=$vaultPepper
DOC_ENCRYPTION_KEY=$docKey

AI_PROVIDER=local
OLLAMA_BASE_URL=http://localhost:11434
OLLAMA_MODEL=llama3.2:3b

STORAGE_ROOT=./storage/documents
"@
    $utf8NoBom = New-Object System.Text.UTF8Encoding($false)
    [System.IO.File]::WriteAllText($envFile, $envContent, $utf8NoBom)

    Write-Host "SUCCESS: Database '$dbName' and user '$appUser' are ready on $dbHost`:$dbPort." -ForegroundColor Green
    Write-Host "SUCCESS: Local .env written to $envFile (gitignored, UTF-8 no BOM, values hidden)." -ForegroundColor Green
}
finally {
    Remove-Item Env:MYSQL_PWD -ErrorAction SilentlyContinue
    if ($bstr -ne [IntPtr]::Zero) {
        [System.Runtime.InteropServices.Marshal]::ZeroFreeBSTR($bstr)
    }
    $rootPass = $null
    $appPass = $null
}
