#!/usr/bin/env bash
# Arranca TODA la plataforma con Docker (base de datos + servidor) y abre el navegador. macOS y Linux.
# Unico requisito: Docker Desktop (macOS) o Docker Engine con el plugin compose (Linux).
# Uso:  ./Iniciar.command            (doble clic en macOS)
#       bash scripts/iniciar.sh [--reiniciar-datos]
set -uo pipefail
cd "$(dirname "$0")/.."

paso()  { printf '\n\033[36m==> %s\033[0m\n' "$1"; }
ok()    { printf '    \033[32m%s\033[0m\n' "$1"; }
aviso() { printf '    \033[33m%s\033[0m\n' "$1"; }
fallo() { printf '\n\033[31m[ERROR] %s\033[0m\n' "$1"; exit 1; }
abrir() { if command -v open >/dev/null 2>&1; then open "$1"; elif command -v xdg-open >/dev/null 2>&1; then xdg-open "$1" >/dev/null 2>&1 & fi; }

REINICIAR=0; [[ "${1:-}" == "--reiniciar-datos" ]] && REINICIAR=1

# --- 1. Docker ---------------------------------------------------------------------------------------
paso 'Comprobando Docker'
if ! command -v docker >/dev/null 2>&1; then
  aviso 'Docker no esta instalado. Instale Docker Desktop (macOS) o Docker Engine (Linux) y vuelva a ejecutar.'
  abrir 'https://www.docker.com/products/docker-desktop/'
  fallo 'Falta Docker.'
fi
if ! docker info >/dev/null 2>&1; then
  if [[ "$(uname)" == "Darwin" ]]; then aviso 'Abriendo Docker Desktop...'; open -a Docker || true
  else aviso 'Inicie Docker (por ejemplo: sudo systemctl start docker).'; fi
  for _ in $(seq 1 48); do docker info >/dev/null 2>&1 && break; printf '.'; sleep 5; done; echo
  docker info >/dev/null 2>&1 || fallo 'Docker no respondio en 4 minutos. Abralo, espere a que este listo y reintente.'
fi
docker compose version >/dev/null 2>&1 || fallo 'Falta el plugin "docker compose". Actualice Docker.'
ok 'Docker listo.'

# --- 2. Configuracion (.env) -----------------------------------------------------------------------
paso 'Preparando la configuracion (.env)'
if [[ ! -f .env ]]; then
  bash scripts/generar-env.sh || fallo 'No se pudo generar .env.'
  ok '.env creado con contrasenias aleatorias (solo en esta PC).'
else ok '.env existente: se reutiliza.'; fi

nueva_clave() { printf 'Demo-%s' "$(LC_ALL=C tr -dc 'ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789' </dev/urandom | head -c 12)"; }
USUARIOS=(
  "ABOGADO1|abogado1@demo.invalid|Abogado (recorrido principal de la demo)"
  "ABOGADO2|abogado2@demo.invalid|Abogado (otra cartera)"
  "REVISOR|abogado3@demo.invalid|Abogado + Revisor"
  "ADMIN|admin@demo.invalid|Administrador del bufete"
  "ASISTENTE|asistente1@demo.invalid|Asistente"
  "AUDITOR|auditor1@demo.invalid|Auditor (solo lectura)"
  "PROVEEDOR|proveedor1@demo.invalid|Proveedor de la plataforma"
  "INDEPENDIENTE|independiente1@individual.demo.invalid|Practica individual (abogada)"
  "REVISOR_INVITADO|revisor.invitado@individual.demo.invalid|Practica individual (revisor invitado)"
)
valor_env() { local v; v="$(grep -m1 "^$1=" .env | cut -d= -f2- | sed 's/[[:space:]]*#.*$//; s/[[:space:]]*$//')"; printf '%s' "${v:-$2}"; }
for u in "${USUARIOS[@]}"; do
  k="SEED_PASSWORD_${u%%|*}"
  if ! grep -q "^$k=" .env; then printf '%s=%s\n' "$k" "$(nueva_clave)" >> .env
  elif [[ -z "$(valor_env "$k" '')" ]]; then
    tmp="$(mktemp)"; sed "s|^$k=.*|$k=$(nueva_clave)|" .env > "$tmp" && cat "$tmp" > .env; rm -f "$tmp"
  fi
done
PUERTO="$(valor_env APP_PORT 8080)"

# --- 3. Puerto libre ---------------------------------------------------------------------------------
PROYECTO="${COMPOSE_PROJECT_NAME:-tramites}"
if [[ -z "$(docker compose --profile app ps -q app 2>/dev/null)" ]]; then
  if (exec 3<>"/dev/tcp/127.0.0.1/$PUERTO") 2>/dev/null; then
    fallo "El puerto $PUERTO esta ocupado por otro programa. Cierrelo o cambie APP_PORT en .env (por ejemplo 8090)."
  fi
fi

# --- 4. Reinicio de datos (opcional) -----------------------------------------------------------------
if [[ $REINICIAR -eq 1 ]]; then
  paso 'Borrando la base de datos de demostracion'
  docker compose --profile app stop app postgres >/dev/null 2>&1
  docker compose --profile app rm -f app postgres >/dev/null 2>&1
  vol="$(docker volume ls -q --filter "label=com.docker.compose.project=$PROYECTO" --filter label=com.docker.compose.volume=tramites_pgdata)"
  [[ -n "$vol" ]] && docker volume rm $vol >/dev/null 2>&1
  ok 'Base borrada: se sembrara de nuevo con las claves de .env.'
fi

# --- 5. Arranque -------------------------------------------------------------------------------------
paso 'Construyendo y arrancando (la PRIMERA vez tarda 5-15 minutos: descarga y compila todo)'
docker compose --profile app up -d --build postgres app || fallo 'docker compose no pudo arrancar los servicios.'

paso "Esperando a que el servidor responda en http://localhost:$PUERTO"
for i in $(seq 1 120); do
  if curl -fsS -o /dev/null "http://localhost:$PUERTO/login" 2>/dev/null; then break; fi
  if [[ "$(docker compose --profile app ps -a --format '{{.State}}' app 2>/dev/null)" == "exited" ]]; then
    docker compose --profile app logs --tail 60 app; fallo 'El servidor se detuvo al arrancar (registro arriba).'
  fi
  [[ $i -eq 120 ]] && { docker compose --profile app logs --tail 60 app; fallo 'El servidor no respondio en 10 minutos.'; }
  printf '.'; sleep 5
done
echo; ok 'Servidor listo.'

# --- 6. Credenciales ---------------------------------------------------------------------------------
mkdir -p secrets
ARCHIVO=secrets/CREDENCIALES-DEMO.txt
{
  echo "Plataforma de Tramites Migratorios - credenciales de DEMOSTRACION (datos ficticios, solo esta PC)"
  echo "Entrar en: http://localhost:$PUERTO/login"; echo
  for u in "${USUARIOS[@]}"; do
    IFS='|' read -r k correo desc <<<"$u"
    printf '%-42s %-20s %s\n' "$correo" "$(valor_env "SEED_PASSWORD_$k" '?')" "$desc"
  done
} > "$ARCHIVO"
chmod 600 "$ARCHIVO" 2>/dev/null || true

printf '\n\033[32m================================================================\n  LISTO: http://localhost:%s\n================================================================\033[0m\n' "$PUERTO"
tail -n +2 "$ARCHIVO" | sed 's/^/  /'
echo; echo "  Guardadas tambien en $ARCHIVO"
[[ -f secrets/credenciales-semilla.local.txt ]] && aviso 'Si esta base ya se habia sembrado antes con "java -jar", las claves validas son las del ultimo bloque de secrets/credenciales-semilla.local.txt. Para usar las de arriba: bash scripts/iniciar.sh --reiniciar-datos'
echo "  Para detener todo: ./Detener.command"; echo
abrir "http://localhost:$PUERTO/"
