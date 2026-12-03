#!/usr/bin/env bash
# macOS: doble clic. Linux: ./Iniciar.command  (o: bash Iniciar.command --reiniciar-datos)
cd "$(dirname "$0")" && bash scripts/iniciar.sh "$@"
echo; read -r -p "Pulse Enter para cerrar esta ventana..." _
