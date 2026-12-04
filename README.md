# Plataforma de Trámites Migratorios

Portal web para bufetes de abogados de migración en Panamá. El bufete prepara sus expedientes, una persona distinta los
revisa y queda constancia de cada paso. **El portal no envía nada al Servicio Nacional de Migración**: la presentación se
hace fuera y aquí se registra.

**Versión 1.0.0** · Aplicación publicada: <https://plataformatramitesmigratorios.vercel.app>

| | |
|---|---|
| Materia | Tópicos Especiales I · Grupo 1SF142 |
| Docente | María Félix Mosquera |
| Equipo | Juan Botacio, Isabella Castro, Luis Ortega y Sebastian Mejía |

## Funciones principales

- Ingreso con segundo factor obligatorio (aplicación de autenticación y códigos de recuperación).
- Bufetes aislados entre sí en la base de datos (Row-Level Security), equipo, roles y matriz de permisos.
- Cartera de clientes, expedientes, formularios por modalidad y documentos con validación del archivo.
- Poderes y autorizaciones de consulta, revisión independiente, subsanación y seguimiento registrado a mano.
- Agenda, avisos, reportes, privacidad (retención, solicitudes e incidentes) y auditoría encadenada.
- Uso desde computadora, tableta y teléfono.

Las comprobaciones con TE, CSS y Registro Público son **simuladas** y se rotulan como tales. La conexión real está
pendiente de acceso institucional.

## Tecnologías

Java 21 · Spring Boot 3.5 · PostgreSQL (Flyway, RLS) · Vite (HTML, CSS y JavaScript) · Docker · Vercel · Supabase

## Arranque rápido (solo Docker)

1. Instale Docker Desktop y ábralo.
2. En la raíz del repositorio ejecute `Iniciar.bat` (Windows) o `Iniciar.command` (macOS y Linux).
3. Abra <http://localhost:8080>. Las claves de demostración se generan en su equipo, en
   `secrets/CREDENCIALES-DEMO.txt`. En el primer ingreso cada cuenta activa su segundo factor.

Para detener: `Detener.bat` o `Detener.command`. Para volver a empezar con datos nuevos (borra la base local):
`Iniciar.bat -ReiniciarDatos`.

## Desarrollo con herramientas locales

Requisitos: JDK 21 o superior (`JAVA_HOME`), Maven 3.9 o superior, Node 24 y Docker.

```bash
bash scripts/generar-env.sh                 # Windows: powershell -File scripts/generar-env.ps1
docker compose up -d postgres
npm --prefix frontend ci
npm --prefix frontend run build
mvn spring-boot:run -Dspring-boot.run.profiles=dev,demo
```

El archivo `.env` y la carpeta `secrets/` nunca se versionan.

## Pruebas

```bash
mvn clean verify                            # pruebas del servidor con PostgreSQL real (requiere Docker)
npm --prefix frontend run lint
npm --prefix frontend test
npm --prefix frontend run contraste
```

Cada cambio en `main` ejecuta estas pruebas en GitHub Actions antes de publicar.

## Despliegue

La aplicación se publica en Vercel como contenedor (`Dockerfile`) con PostgreSQL en Supabase. Variables, respaldo,
restauración y recuperación: Documentos 2 y 7.

## Estructura

| Carpeta | Contenido |
|---|---|
| `src/main` | Servidor (Java) y migraciones de la base de datos |
| `src/test` | Pruebas del servidor |
| `frontend` | Páginas, portal y pruebas de la interfaz |
| `docker`, `docker-compose.yml` | Base de datos y servicios locales |
| `scripts` | Variables de entorno, arranque, respaldo y restauración |
| `documentacion` | Documentación de la entrega |

## Documentación

Empiece por [`documentacion/LEEME.docx`](documentacion/LEEME.docx) y por [el índice general](documentacion/01-Documentacion-del-Software/00-Indice-General.docx).

### 1. Documentación del software (`documentacion/01-Documentacion-del-Software/`)

| Documento | Archivo |
|---|---|
| Manual de usuario | `01-Manual-de-Usuario.docx` |
| Instalación y configuración | `02-Manual-de-Instalacion-y-Configuracion.docx` |
| Arquitectura | `03-Documento-de-Arquitectura.docx` |
| API e interfaces | `04-Especificacion-de-API-e-Interfaces.docx` |
| Modelo de datos | `05-Modelo-de-Datos.docx` |
| Plan de pruebas y resultados | `06-Plan-de-Pruebas-y-Resultados.docx` |
| Despliegue y recuperación | `07-Guia-de-Despliegue-y-Recuperacion-DR.docx` |
| Dependencias y licencias | `08-Inventario-de-Dependencias-y-Licencias-SBOM.docx` |
| Credenciales y accesos (sin secretos) | `09-Matriz-de-Credenciales-y-Accesos.docx` |
| Requisitos (SRS/SDD) | `10-Documento-de-Requisitos-SRS-SDD.docx` |
| Acta de entrega y recepción | `11-Acta-de-Entrega-Recepcion.docx` |
| Anexos A a G y contrato OpenAPI | `Anexos/` |

### 2. Calidad y pruebas (`documentacion/02-Calidad-y-Pruebas/`)

| Documento | Archivo |
|---|---|
| Reporte ejecutivo de pruebas y evaluación ISO/IEC 25010 | `01-Reporte-Ejecutivo-de-Pruebas.docx` |
| Informe de SonarQube (métricas, 13 bugs y deuda técnica) | `02-Informe-SonarQube.docx` |
| Evidencias por fecha: E2E, pantallas pequeñas, Lighthouse y SonarQube | `Evidencias/` |

## Seguridad

- No hay contraseñas, claves ni respaldos en el repositorio. Los secretos viven en variables de entorno.
- Los datos de la demostración son ficticios.
