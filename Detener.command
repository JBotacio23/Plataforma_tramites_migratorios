#!/usr/bin/env bash
# macOS: doble clic. Linux: ./Detener.command. Detiene servidor y base; los datos se conservan.
cd "$(dirname "$0")" && docker compose --profile app stop app postgres
echo; echo "Plataforma detenida. Los datos se conservan. Para volver a usarla: Iniciar.command"
read -r -p "Pulse Enter para cerrar esta ventana..." _
