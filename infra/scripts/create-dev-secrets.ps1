$ErrorActionPreference = "Stop"

# Generate local development secret files in infra\secrets\ if missing.
# Never overwrites existing files and never prints secret values.

$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$secretsDir = Resolve-Path (Join-Path $scriptDir "..\secrets")

$files = @(
    "postgres_password.txt",
    "migrator_password.txt",
    "app_password.txt",
    "role_manager_password.txt",
    "jwt_secret.txt",
    "refresh_token_pepper.txt",
    "ticket_hmac_key_1.txt"
)

$utf8NoBom = New-Object System.Text.UTF8Encoding($false)
$rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()

try {
    foreach ($fname in $files) {
        $target = Join-Path $secretsDir $fname
        if (Test-Path $target) {
            Write-Output "KEEP: $fname already exists (not overwritten)"
            continue
        }

        $bytes = New-Object byte[] 32
        $rng.GetBytes($bytes)
        $hex = -join ($bytes | ForEach-Object { $_.ToString("x2") })
        [System.Array]::Clear($bytes, 0, $bytes.Length)

        [System.IO.File]::WriteAllText($target, $hex, $utf8NoBom)

        # Restrict ACL to current user only on Windows
        $currentUser = [System.Security.Principal.WindowsIdentity]::GetCurrent().Name
        & icacls $target /inheritance:r /grant:r "${currentUser}:(F)" | Out-Null

        Write-Output "CREATED: $fname (32-byte hex secret, restricted ACL)"
    }
}
finally {
    $rng.Dispose()
}
