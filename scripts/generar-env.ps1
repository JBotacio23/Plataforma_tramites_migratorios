<#
 Genera .env a partir de .env.example con contrasenias aleatorias (CSPRNG).
 Uso: powershell -File scripts/generar-env.ps1 [-Force]
#>
param([switch]$Force)
$ErrorActionPreference = 'Stop'
Set-Location (Join-Path $PSScriptRoot '..')

if ((Test-Path .env) -and -not $Force) {
  Write-Error '.env ya existe; use -Force para regenerarlo (se pierden las contrasenias actuales).'
  exit 1
}

$rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
function New-Alnum([int]$n) {
  $chars = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789'
  $b = New-Object byte[] 1
  $sb = New-Object System.Text.StringBuilder
  while ($sb.Length -lt $n) {
    $rng.GetBytes($b)
    if ($b[0] -lt 248) { [void]$sb.Append($chars[$b[0] % 62]) }   # 248 = 62*4 (sin sesgo)
  }
  $sb.ToString()
}
function New-Base64Key {
  $b = New-Object byte[] 32
  $rng.GetBytes($b)
  [Convert]::ToBase64String($b)
}

$valores = @{
  POSTGRES_SUPERUSER_PASSWORD = New-Alnum 32
  POSTGRES_OWNER_PASSWORD     = New-Alnum 32
  POSTGRES_APP_PASSWORD       = New-Alnum 32
  SONAR_DB_PASSWORD           = New-Alnum 32
  SONAR_ADMIN_NEW_PASSWORD    = (New-Alnum 24) + 'Aa1'
  APP_CRYPTO_KEY              = New-Base64Key
}

$salida = New-Object System.Collections.Generic.List[string]
foreach ($linea in Get-Content .env.example -Encoding UTF8) {
  if ($linea -match '^([A-Z0-9_]+)=(.*)$') {
    $clave = $Matches[1]
    $valor = ($Matches[2] -replace '\s+#.*$', '').TrimEnd()
    if ($valores.ContainsKey($clave)) { $valor = $valores[$clave] }
    $salida.Add("$clave=$valor")
  } else {
    $salida.Add($linea)
  }
}
[System.IO.File]::WriteAllLines((Join-Path (Get-Location) '.env'), $salida, (New-Object System.Text.UTF8Encoding($false)))
Write-Host '.env generado (contrasenias aleatorias). No lo versione.'
