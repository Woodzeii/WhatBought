param(
    [Parameter(Mandatory)][string]$UnsignedApk,
    [Parameter(Mandatory)][string]$OutputApk,
    [string]$SigningDirectory = (Join-Path (Split-Path $PSScriptRoot -Parent) 'Signing')
)
$ErrorActionPreference = 'Stop'
if (Test-Path -LiteralPath $OutputApk) { throw 'Output already exists' }
$signer = Join-Path $SigningDirectory 'apksigner.jar'
$store = Join-Path $SigningDirectory 'whatbought.p12'
$password = Get-Content -LiteralPath (Join-Path $SigningDirectory 'password.dpapi') | ConvertTo-SecureString
$expected = '9AA10F5F21A63E08A02BE939ED6FBA8A78AA4F0949FF485CD4ED315754353952'
try {
    $env:WB_APK_PASSWORD = [System.Net.NetworkCredential]::new('', $password).Password
    & java -jar $signer sign --ks $store --ks-type PKCS12 --ks-key-alias whatbought --ks-pass env:WB_APK_PASSWORD --key-pass env:WB_APK_PASSWORD --v4-signing-enabled false --out $OutputApk $UnsignedApk
    if ($LASTEXITCODE) { throw 'Signing failed' }
} finally {
    Remove-Item Env:WB_APK_PASSWORD -ErrorAction SilentlyContinue
    $password.Dispose()
}
$result = & java -jar $signer verify --verbose --print-certs $OutputApk
if ($LASTEXITCODE -or !($result -match "certificate SHA-256 digest: $expected")) {
    throw 'Signature verification failed'
}
$result
Get-FileHash -LiteralPath $OutputApk
