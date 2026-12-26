param(
    [Parameter(Mandatory)][string]$BackupPath,
    [string]$SigningDirectory = (Join-Path (Split-Path $PSScriptRoot -Parent) 'Signing')
)
$ErrorActionPreference = 'Stop'
if (Test-Path -LiteralPath $BackupPath) { throw 'Choose a new backup path' }
$password = Get-Content -LiteralPath (Join-Path $SigningDirectory 'password.dpapi') | ConvertTo-SecureString
$backup = Read-Host 'New password for offline PKCS12 backup (at least 16 characters)' -AsSecureString
if ($backup.Length -lt 16) { throw 'Password too short' }
$again = Read-Host 'Repeat backup password' -AsSecureString
try {
    $env:WB_BACKUP = [System.Net.NetworkCredential]::new('', $backup).Password
    if ($env:WB_BACKUP -cne [System.Net.NetworkCredential]::new('', $again).Password) { throw 'Passwords differ' }
    $env:WB_ORIGINAL = [System.Net.NetworkCredential]::new('', $password).Password
    $tool = 'C:\Program Files\Java\jre1.8.0_491\bin\keytool.exe'
    $source = Join-Path $SigningDirectory 'whatbought.p12'
    & $tool -importkeystore -srckeystore $source -srcstoretype PKCS12 -srcstorepass:env WB_ORIGINAL -srcalias whatbought -destkeystore $BackupPath -deststoretype PKCS12 -deststorepass:env WB_BACKUP -destkeypass:env WB_BACKUP
    if ($LASTEXITCODE) { throw 'Backup failed' }
    & $tool -list -keystore $BackupPath -storetype PKCS12 -storepass:env WB_BACKUP -alias whatbought
    if ($LASTEXITCODE) { throw 'Backup verification failed' }
} finally {
    Remove-Item Env:WB_ORIGINAL,Env:WB_BACKUP -ErrorAction SilentlyContinue
    $password.Dispose()
    $backup.Dispose()
    $again.Dispose()
}
