@echo off
rem Doble clic: detiene el servidor y la base de datos. Los datos se conservan para la proxima vez.
cd /d "%~dp0"
docker compose --profile app stop app postgres
echo.
echo Plataforma detenida. Los datos se conservan. Para volver a usarla: Iniciar.bat
pause
