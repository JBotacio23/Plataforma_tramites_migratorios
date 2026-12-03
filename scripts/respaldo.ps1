# Envoltorio para Windows: ejecuta scripts/respaldo.sh con el bash de Git for Windows (no el de WSL).
# Uso: powershell -ExecutionPolicy Bypass -File scripts/respaldo.ps1
$bash = "$env:ProgramFiles\Git\bin\bash.exe"
if (-not (Test-Path $bash)) { $bash = (Get-Command bash -ErrorAction SilentlyContinue | Where-Object { $_.Source -notlike '*System32*' } | Select-Object -First 1).Source }
if (-not $bash) { Write-Error 'Falta bash: instale Git for Windows.'; exit 1 }
& $bash (Join-Path $PSScriptRoot 'respaldo.sh') @args
exit $LASTEXITCODE
