# Backend EMS Store

API REST construida con Spring Boot, Java 21, Maven y MySQL Connector/J. El código y el Dockerfile están en `backend/`.

## Ejecutar localmente

Requisitos: Java 21 y una base MySQL/TiDB accesible. Desde PowerShell, inicia el backend en `backend/` con `mvnw.cmd spring-boot:run`. Antes, configura `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `JWT_SECRET`, `RESEND_API_KEY`, `MAIL_FROM`, `FRONTEND_URL` y `EMAIL_ENCRYPTION_KEY` como variables de entorno. No guardes sus valores en el repositorio.

La configuración local predeterminada apunta a MySQL en `localhost:3306/ems_store`. El backend escucha en el puerto indicado por `PORT` o, localmente, en 8080. Estado: `GET /api/health`.

## Desplegar en Render con TiDB Cloud

El archivo raíz `render.yaml` configura Render para construir `backend/Dockerfile` con Docker y Java 21. Crea el servicio desde un Blueprint conectado al repositorio. Si lo configuras manualmente, selecciona Docker y `backend` como directorio raíz.

Configura estos valores en Render; coloca los secretos únicamente en sus campos de variables de entorno:

- `DB_URL`: URL JDBC entregada por TiDB Cloud, con TLS habilitado. No incluyas credenciales en la URL.
- `DB_USERNAME` y `DB_PASSWORD`: credenciales del usuario de base de datos.
- `JWT_SECRET`: clave aleatoria de al menos 32 caracteres.
- `RESEND_API_KEY`: clave de API de Resend.
- `MAIL_FROM`: remitente en un dominio verificado en Resend, por ejemplo `EMS Store <no-reply@tu-dominio.com>`.
- `FRONTEND_URL`: origen HTTPS del frontend, sin barra final.
- `EMAIL_ENCRYPTION_KEY`: clave AES de 32 bytes codificada en Base64. En PowerShell puedes generarla con `[Convert]::ToBase64String([Security.Cryptography.RandomNumberGenerator]::GetBytes(32))`; conserva la misma clave al reiniciar/desplegar.

Para una base existente, aplica una sola vez `src/main/resources/db/migration/V20261201_01__password_reset_outbox.sql` antes del despliegue. La aplicación no usa Flyway/Liquibase: `schema.sql` crea las tablas en instalaciones nuevas, pero no altera tablas existentes. En Render agrega las cuatro variables anteriores en Environment, confirma el dominio y sus registros DNS en Resend y conserva la misma `EMAIL_ENCRYPTION_KEY` entre despliegues. La cola reside en MySQL y se recupera al reiniciar; no depende del disco efímero de Render.

En TiDB Cloud, permite el acceso de red desde el servicio de Render y usa los datos del diálogo **Connect**. TiDB Cloud Starter y Essential requieren TLS. Después del despliegue, comprueba `https://<servicio>.onrender.com/api/health`.

## Endpoints principales

- Autenticación y cuenta: `/api/auth/**`.
- Productos, variantes, catálogos, inventario y movimientos: `/api/**`.
- Estado: `GET /api/health`.

La API requiere autenticación para las rutas protegidas. Configura las cuentas iniciales y sus contraseñas de forma segura antes de dar acceso al sistema.
