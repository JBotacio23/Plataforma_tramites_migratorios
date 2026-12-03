@echo off
rem Doble clic: arranca la base de datos y el servidor con Docker y abre el navegador.
rem Para empezar con datos de demostracion limpios:  Iniciar.bat -ReiniciarDatos
cd /d "%~dp0"
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\iniciar.ps1" %*
echo.
pause
