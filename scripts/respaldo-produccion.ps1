# Respaldo de PRODUCCION y ensayo de restauracion en un solo paso (HU-145).
# La contrasena se pide oculta: no queda en el historial de la terminal ni se escribe en ningun archivo.
# Uso (desde la carpeta del proyecto): powershell -ExecutionPolicy Bypass -File scripts/respaldo-produccion.ps1
$ErrorActionPreference = 'Stop'
$raiz = Split-Path $PSScriptRoot -Parent
Set-Location $raiz

docker info *> $null
if ($LASTEXITCODE -ne 0) { Write-Host 'Docker Desktop esta apagado: abrelo, espera un minuto y repite.' -ForegroundColor Red; exit 1 }

$proyecto = $env:SUPABASE_REF
if ([string]::IsNullOrWhiteSpace($proyecto)) { $proyecto = Read-Host 'Referencia del proyecto de Supabase (Settings > General)' }
if ($proyecto -notmatch '^[a-z0-9]{16,24}$') { Write-Host 'La referencia del proyecto no es valida.' -ForegroundColor Red; exit 1 }

$segura = Read-Host 'Contrasena del usuario postgres de Supabase (no se muestra al escribirla)' -AsSecureString
$clave = (New-Object System.Net.NetworkCredential('', $segura)).Password
if ([string]::IsNullOrWhiteSpace($clave)) { Write-Host 'No escribiste la contrasena.' -ForegroundColor Red; exit 1 }

try {
    $env:RESPALDO_DB_URL = 'postgresql://postgres.' + $proyecto + ':' + [uri]::EscapeDataString($clave) +
        '@aws-1-us-east-1.pooler.supabase.com:5432/postgres?sslmode=require'
    $env:RESPALDO_ETIQUETA = 'produccion'
    $antes = Get-Date
    & "$PSScriptRoot\respaldo.ps1"
    if ($LASTEXITCODE -ne 0) { Write-Host 'EL RESPALDO FALLO. Revisa el mensaje de arriba.' -ForegroundColor Red; exit 1 }
}
finally {
    Remove-Item Env:RESPALDO_DB_URL, Env:RESPALDO_ETIQUETA -ErrorAction SilentlyContinue
    $clave = $null
}

$dump = Get-ChildItem "$raiz\respaldos\*-produccion.dump" |
    Where-Object { $_.Name -notlike '*.flyway.dump' -and $_.LastWriteTime -ge $antes.AddMinutes(-1) } |
    Sort-Object LastWriteTime | Select-Object -Last 1
if (-not $dump) { Write-Host 'No se encontro el archivo del respaldo.' -ForegroundColor Red; exit 1 }

Write-Host "`n==> Ensayo de restauracion (en una base temporal; no toca produccion)"
& "$PSScriptRoot\restaurar.ps1" "respaldos/$($dump.Name)"
if ($LASTEXITCODE -eq 0) { Write-Host "`nLISTO: respaldo APROBADO." -ForegroundColor Green }
else { Write-Host "`nEl ensayo NO fue aprobado. Avisa antes de seguir." -ForegroundColor Red }
