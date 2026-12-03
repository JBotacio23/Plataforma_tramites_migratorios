<#
 Arranca TODA la plataforma con Docker (base de datos + servidor) y abre el navegador.
 Unico requisito en la PC: Docker Desktop. No hace falta Java, Maven ni Node: se compilan dentro de Docker.

 Uso (normalmente con doble clic en Iniciar.bat):
   powershell -ExecutionPolicy Bypass -File scripts\iniciar.ps1                 # arrancar
   powershell -ExecutionPolicy Bypass -File scripts\iniciar.ps1 -ReiniciarDatos # borrar la base demo y sembrarla de nuevo
#>
param([switch]$ReiniciarDatos)
# 'Continue' a proposito: en Windows PowerShell 5.1, 'Stop' + redirigir stderr de un programa externo (docker) lo
# convierte en error fatal. Los fallos se comprueban con $LASTEXITCODE.
$ErrorActionPreference = 'Continue'
Set-Location (Join-Path $PSScriptRoot '..')
$Host.UI.RawUI.WindowTitle = 'Tramites Migratorios - arranque'

function Paso([string]$m) { Write-Host "`n==> $m" -ForegroundColor Cyan }
function Ok([string]$m) { Write-Host "    $m" -ForegroundColor Green }
function Aviso([string]$m) { Write-Host "    $m" -ForegroundColor Yellow }
function Fallo([string]$m) { Write-Host "`n[ERROR] $m" -ForegroundColor Red; exit 1 }

# --- 1. Docker ---------------------------------------------------------------------------------------
Paso 'Comprobando Docker'
if (-not (Get-Command docker -ErrorAction SilentlyContinue)) {
  Aviso 'Docker Desktop no esta instalado. Se abrira la pagina de descarga.'
  Aviso 'Instalelo, reinicie la PC si lo pide, abra Docker Desktop una vez y vuelva a ejecutar Iniciar.bat.'
  Start-Process 'https://www.docker.com/products/docker-desktop/'
  Fallo 'Falta Docker Desktop.'
}
function DockerListo { docker info *> $null; return ($LASTEXITCODE -eq 0) }
if (-not (DockerListo)) {
  $rutas = @("$env:ProgramFiles\Docker\Docker\Docker Desktop.exe", "${env:LOCALAPPDATA}\Docker\Docker Desktop.exe")
  $exe = $rutas | Where-Object { Test-Path $_ } | Select-Object -First 1
  if ($exe) { Aviso 'Abriendo Docker Desktop...'; Start-Process $exe } else { Aviso 'Abra Docker Desktop manualmente.' }
  $limite = (Get-Date).AddMinutes(4)
  while (-not (DockerListo)) {
    if ((Get-Date) -gt $limite) { Fallo 'Docker no respondio en 4 minutos. Abra Docker Desktop, espere a que diga "Engine running" y reintente.' }
    Write-Host -NoNewline '.'; Start-Sleep -Seconds 5
  }
  Write-Host ''
}
docker compose version *> $null
if ($LASTEXITCODE -ne 0) { Fallo 'Esta version de Docker no trae "docker compose". Actualice Docker Desktop.' }
Ok 'Docker listo.'

# --- 2. Configuracion (.env) -----------------------------------------------------------------------
Paso 'Preparando la configuracion (.env)'
if (-not (Test-Path .env)) {
  & powershell -NoProfile -ExecutionPolicy Bypass -File (Join-Path $PSScriptRoot 'generar-env.ps1')
  if ($LASTEXITCODE -ne 0) { Fallo 'No se pudo generar .env.' }
  Ok '.env creado con contrasenias aleatorias (solo en esta PC).'
} else { Ok '.env existente: se reutiliza.' }

$rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
function Nueva-Clave {
  $chars = 'ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789'   # sin 0/O/1/l para dictarla sin errores
  $b = New-Object byte[] 1; $sb = New-Object System.Text.StringBuilder
  while ($sb.Length -lt 12) { $rng.GetBytes($b); if ($b[0] -lt 224) { [void]$sb.Append($chars[$b[0] % 56]) } }
  'Demo-' + $sb.ToString()
}
$USUARIOS = [ordered]@{
  'ABOGADO1'         = @('abogado1@demo.invalid', 'Abogado (recorrido principal de la demo)')
  'ABOGADO2'         = @('abogado2@demo.invalid', 'Abogado (otra cartera)')
  'REVISOR'          = @('abogado3@demo.invalid', 'Abogado + Revisor')
  'ADMIN'            = @('admin@demo.invalid', 'Administrador del bufete')
  'ASISTENTE'        = @('asistente1@demo.invalid', 'Asistente')
  'AUDITOR'          = @('auditor1@demo.invalid', 'Auditor (solo lectura)')
  'PROVEEDOR'        = @('proveedor1@demo.invalid', 'Proveedor de la plataforma')
  'INDEPENDIENTE'    = @('independiente1@individual.demo.invalid', 'Practica individual (abogada)')
  'REVISOR_INVITADO' = @('revisor.invitado@individual.demo.invalid', 'Practica individual (revisor invitado)')
}
$lineas = [System.Collections.Generic.List[string]]::new([string[]](Get-Content .env -Encoding UTF8))
$cambios = $false
foreach ($k in $USUARIOS.Keys) {
  $nombre = "SEED_PASSWORD_$k"
  $i = -1; for ($j = 0; $j -lt $lineas.Count; $j++) { if ($lineas[$j] -match "^$nombre=") { $i = $j; break } }
  if ($i -lt 0) { $lineas.Add("$nombre=$(Nueva-Clave)"); $cambios = $true }
  elseif ($lineas[$i] -match "^$nombre=\s*(#.*)?$") { $lineas[$i] = "$nombre=$(Nueva-Clave)"; $cambios = $true }
}
if ($cambios) { [System.IO.File]::WriteAllLines((Join-Path (Get-Location) '.env'), $lineas, (New-Object System.Text.UTF8Encoding($false))) }
function Valor-Env([string]$k, [string]$def) {
  $l = $lineas | Where-Object { $_ -match "^$k=" } | Select-Object -First 1
  if (-not $l) { return $def }
  $v = ($l -replace "^$k=", '') -replace '\s+#.*$', ''
  if ($v.Trim()) { $v.Trim() } else { $def }
}
$puerto = [int](Valor-Env 'APP_PORT' '8080')

# --- 3. Puerto libre ---------------------------------------------------------------------------------
$proyecto = if ($env:COMPOSE_PROJECT_NAME) { $env:COMPOSE_PROJECT_NAME } else { 'tramites' }
$propio = [bool](docker compose --profile app ps -q app 2>$null)
if (-not $propio) {
  try { $t = [Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback, $puerto); $t.Start(); $t.Stop() }
  catch { Fallo "El puerto $puerto esta ocupado por otro programa. Cierrelo o cambie APP_PORT en .env (por ejemplo 8090)." }
}

# --- 4. Reinicio de datos (opcional) -----------------------------------------------------------------
if ($ReiniciarDatos) {
  Paso 'Borrando la base de datos de demostracion'
  docker compose --profile app stop app postgres *> $null
  docker compose --profile app rm -f app postgres *> $null
  $vol = docker volume ls -q --filter "label=com.docker.compose.project=$proyecto" --filter 'label=com.docker.compose.volume=tramites_pgdata'
  if ($vol) { docker volume rm $vol *> $null }
  Ok 'Base borrada: se sembrara de nuevo con las claves de .env.'
}

# --- 5. Arranque -------------------------------------------------------------------------------------
Paso 'Construyendo y arrancando (la PRIMERA vez tarda 5-15 minutos: descarga y compila todo)'
docker compose --profile app up -d --build postgres app
if ($LASTEXITCODE -ne 0) { Fallo 'docker compose no pudo arrancar los servicios (revise el mensaje de arriba).' }

Paso "Esperando a que el servidor responda en http://localhost:$puerto"
$limite = (Get-Date).AddMinutes(10)
while ($true) {
  try { $r = Invoke-WebRequest -UseBasicParsing -TimeoutSec 5 "http://localhost:$puerto/login"; if ($r.StatusCode -eq 200) { break } } catch { }
  $estado = docker compose --profile app ps -a --format '{{.State}}' app 2>$null
  if ($estado -eq 'exited') { docker compose --profile app logs --tail 60 app; Fallo 'El servidor se detuvo al arrancar (registro arriba).' }
  if ((Get-Date) -gt $limite) { docker compose --profile app logs --tail 60 app; Fallo 'El servidor no respondio en 10 minutos (registro arriba).' }
  Write-Host -NoNewline '.'; Start-Sleep -Seconds 5
}
Write-Host ''
Ok 'Servidor listo.'

# --- 6. Credenciales ---------------------------------------------------------------------------------
New-Item -ItemType Directory -Force secrets | Out-Null
$archivo = 'secrets\CREDENCIALES-DEMO.txt'
$txt = @("Plataforma de Tramites Migratorios - credenciales de DEMOSTRACION (datos ficticios, solo esta PC)",
         "Entrar en: http://localhost:$puerto/login", "")
foreach ($k in $USUARIOS.Keys) { $txt += ('{0,-42} {1,-20} {2}' -f $USUARIOS[$k][0], (Valor-Env "SEED_PASSWORD_$k" '?'), $USUARIOS[$k][1]) }
[System.IO.File]::WriteAllLines((Join-Path (Get-Location) $archivo), [string[]]$txt, (New-Object System.Text.UTF8Encoding($false)))

Write-Host "`n================================================================" -ForegroundColor Green
Write-Host "  LISTO: http://localhost:$puerto" -ForegroundColor Green
Write-Host "================================================================" -ForegroundColor Green
$txt | Select-Object -Skip 1 | ForEach-Object { Write-Host "  $_" }
Write-Host "`n  Guardadas tambien en $archivo"
if (Test-Path 'secrets\credenciales-semilla.local.txt') {
  Aviso 'Si esta base ya se habia sembrado antes con "java -jar", las claves validas son las de'
  Aviso 'secrets\credenciales-semilla.local.txt (ultimo bloque). Para usar las de arriba: Iniciar.bat -ReiniciarDatos'
}
Write-Host "  Para detener todo: Detener.bat`n"
Start-Process "http://localhost:$puerto/"
