# Guía de despliegue (VPS con Docker)

## Requisitos
Un servidor Linux (2 GB RAM mínimo), Docker + Docker Compose, un dominio y HTTPS delante de la API (Caddy o Nginx).

## Primer despliegue
1. Clona el repositorio en el servidor.
2. `cp .env.example .env` y rellena todo. Genera el secreto JWT con `openssl rand -base64 64`.
3. `docker compose up -d --build`
4. Flyway crea el esquema (V1), los datos iniciales (V2) y la alineación (V3) en la BD vacía. Revisa con `docker compose logs -f api` hasta ver "Started CheermanagerApplication".
5. Comprueba: `curl http://127.0.0.1:8081/actuator/health` → `{"status":"UP"}`.
6. Entra con el usuario `superadmin` (clave = `APP_BOOTSTRAP_ADMIN_PASSWORD`) y **cámbiala**.
7. Crea el primer club con `POST /api/clubes` (marca `cargarPlantilla` para niveles y divisiones de ejemplo).

## HTTPS (Caddy, lo más simple)
```
api.tudominio.com {
    reverse_proxy 127.0.0.1:8081
}
```
Pon `CORS_ALLOWED_ORIGINS` con el dominio exacto del frontend.

**Sesión en cookie (front y API en el mismo dominio padre).** El token de sesión viaja en una cookie HttpOnly `cm_sesion` (`Secure`, `SameSite=Strict`, `Path=/api`), puesta por la API. Para que el navegador la envíe, el front y la API deben ser del mismo sitio: por ejemplo `app.tudominio.com` y `api.tudominio.com`. Con dominios distintos (otro `*.vercel.app`) la cookie no se enviaría o la bloquearía Safari. `CORS_ALLOWED_ORIGINS` debe ser el origen exacto del front: además de CORS, las escrituras autenticadas por cookie exigen ese `Origin` (defensa CSRF). **`TOKEN_EN_CUERPO` es `false` por defecto** (el token solo viaja en la cookie): ponlo en `true` únicamente mientras migras de Bearer a cookie. **Cambio de clave:** al cambiar o restablecer la clave se cierran todas las demás sesiones de ese usuario (columna `usuarios.sesiones_desde_ms`, V73); quien cambia su propia clave recibe una sesión nueva en la misma respuesta. Variables: `SESION_COOKIE_SECURE` (`true`; `false` solo en local con http), `SESION_COOKIE_SAME_SITE` (`Strict`), `SESION_COOKIE_DOMINIO` (vacío) y `TOKEN_EN_CUERPO`. **Orden para pasar de Bearer a cookie:** 1) desplegar la API con `TOKEN_EN_CUERPO=true`; 2) desplegar el front nuevo (quien tenga la sesión abierta deberá iniciar sesión otra vez); 3) poner `TOKEN_EN_CUERPO=false`. Comprobación: tras iniciar sesión, en las herramientas del navegador la cookie `cm_sesion` debe aparecer como HttpOnly y el almacenamiento local no debe contener ningún token.

**IP real del cliente.** La API la usa en el límite de intentos (login y recuperar clave), el registro de accesos (login, logout y accesos de soporte), la auditoría y las aceptaciones legales y autorizaciones (evidencia). Se resuelve en un único lugar (`security/ClienteIp`): si quien conecta es un proxy local o de red privada (incluida la red Docker y la red compartida `100.64.0.0/10` de algunos hostings) se toma la **última** entrada de `X-Forwarded-For`; si quien conecta es una IP pública, el encabezado se ignora. El valor se valida como IP antes de guardarlo.
- **Caddy** ya envía el encabezado y lo reescribe con la IP real: no hace falta nada.
- **Nginx:** añade `proxy_set_header X-Forwarded-For $remote_addr;` (o `$proxy_add_x_forwarded_for`; la API usa la última entrada, así que las dos sirven).
- **CDN u otro proxy delante del proxy propio** (por ejemplo Cloudflare): si Caddy/Nginx no lo conoce como proxy de confianza, verá la IP del CDN y todos los usuarios aparecerán con ella. En Caddy se configura con `trusted_proxies` en el bloque `servers`; en Nginx con el módulo `realip`. Comprueba siempre el resultado (ver abajo).
- **No publiques el puerto 8081**: debe seguir en `127.0.0.1`, de modo que solo el proxy llegue a la API.
- `FORWARD_HEADERS_STRATEGY` **no** cambia la IP del cliente (solo esquema y host).
- Si algún día corres más de una instancia de la API, el contador del límite de intentos no se comparte entre ellas.
- **Caché de autorización (PERF-02).** Para no consultar la base de datos varias veces en cada petición, la API guarda 30 segundos (por club y usuario) si el usuario existe y qué permisos tiene (`security/AutorizacionCache`). Todo cambio de rol, de permisos o de estado del usuario (editar, desactivar, eliminar, anonimizar) invalida el caché y se nota **al instante en esa instancia**. Lo que no pasa por esos cambios (por ejemplo, editar datos directamente en la base de datos) tarda hasta 30 s. **Con más de una instancia de la API**, las demás se enteran de un cambio solo al vencer esos 30 s: hoy corres una sola; si escalas, tenlo presente. Reiniciar la API vacía el caché. Si añades código que escribe usuarios, roles o permisos, `InvalidacionAutorizacionArquitecturaTest` falla hasta que invalide el caché.
- **Comprobación tras desplegar:** inicia sesión y mira la última fila de `log_accesos`: `ip_origen` debe ser **tu IP pública**, no `127.0.0.1` ni `172.x`. Los registros anteriores al cambio conservan la IP del proxy.

## Base de datos que ya existe (producción actual)
Si tu BD fue creada con los scripts 01 y 02 y no tiene tabla `flyway_schema_history`, arranca la app con `baseline-version=2` (ya viene así): Flyway la marca como V2 y aplica solo V3. **Haz respaldo antes.**
Antes de migrar prueba en una copia: `ops/probar_esquema.sh`.

## Actualizar versión
`git pull && docker compose up -d --build`. Las migraciones nuevas corren solas. Regla: **nunca edites una migración ya aplicada**; crea V4, V5…

## Antes de correr más de una instancia de la API
**Hoy se corre UNA sola instancia.** El código ya tolera dos o más en lo crítico (revocación de tokens y tareas programadas); quedan los puntos de abajo marcados como pendientes.

| Pieza | Dónde está | Qué pasa con varias instancias | Qué cambiar antes de escalar |
|---|---|---|---|
| **Revocación de tokens** (cerrar sesión y renovar) | `security/TokenBlacklistService` | **Resuelto.** Cada instancia relee las revocaciones de la base cada 30 s (`sincronizar`), así que un cierre de sesión hecho en una vale en las demás en menos de 30 s. Sigue sin consultar la base por petición. | Nada. |
| **Caché de autorización** (permisos y existencia del usuario, 30 s) | `security/AutorizacionCache` | Cada `olvidar...` invalida solo la caché de **esa** instancia; las demás se enteran al vencer el TTL (hasta 30 s): un usuario desactivado o con un permiso quitado puede seguir entrando ese rato. | Un contador de "versión de autorización" en la base que se incremente en cada invalidación; cada instancia lo mira cada pocos segundos y vacía su caché si cambió. |
| **Límite de intentos por IP** (login, recuperar y restablecer clave) | `security/LimitadorIntentos`, `RateLimitFilter` | Cada instancia cuenta por separado: el límite efectivo se multiplica por el número de instancias. El bloqueo **por cuenta** (`AuthService`) está en la base y sigue siendo global. | Normalmente nada (es un freno complementario). Si hiciera falta un límite exacto, llevar el contador a la base. |
| **Tareas programadas** | `FacturacionMensualJob`, `RecordatoriosMoraJob`, `GastosRecurrentesJob` | **Resuelto.** Facturación mensual y gastos recurrentes son idempotentes (unicidad en la base). Los recordatorios de mora (envían correo/WhatsApp) toman un candado diario en `job_ejecuciones` (`JobLock`, V72): solo una instancia los envía por día. Si la base falla al tomar el candado, ese día se omite en vez de duplicar. | Nada. |

Otros puntos a tener en cuenta:
- Los archivos subidos (`uploads`) viven en un volumen local: con varias instancias deben ir a un almacenamiento compartido.
- Un despliegue en el que la versión vieja y la nueva corren unos segundos a la vez es una versión corta de este mismo problema; con "detener y arrancar" no ocurre.
- `InvalidacionAutorizacionArquitecturaTest` y las pruebas de aislamiento entre clubes siguen valiendo, pero **no** prueban nada de esto: tendrás que añadir pruebas con dos instancias simuladas.

## Respaldos y vigilancia
Todo está descrito en **`docs/GUIA_OPERACION.md`**. Resumen: instala `ops/crontab.ejemplo` (respaldo diario, prueba mensual de restauración y vigilante cada 5 minutos), crea `/etc/cheermanager/ops.env` (permisos 600) con la base y los canales de alerta (`ALERTA_TELEGRAM_*` o `ALERTA_WEBHOOK_URL`) y configura `RCLONE_REMOTE` para copiar los respaldos **fuera del servidor**.
Restaurar a mano: `ops/restore.sh`. Un respaldo que nunca se restauró no es un respaldo: la prueba mensual lo hace sola.

## Logs
Docker rota los logs solos (10 MB x 5 archivos por servicio, ver `docker-compose.yml`). Cada línea lleva `[rid]`, el id de la petición, que también viaja en la cabecera `X-Request-Id`. Si un usuario reporta un error, pídele ese id y busca `docker compose logs api | grep <rid>`.

## Configuración opcional y fotos
- **Variables:** el servicio `api` del compose pasa al contenedor las variables opcionales (Wompi, SMTP, WhatsApp, límites de intentos, logs, etc.) **solo si están en tu `.env`**; las que no pongas usan el valor por defecto de la aplicación. La lista completa y sus ejemplos están en `env.example`. Tras editar `.env`: `docker compose up -d` y comprueba con `docker compose config` (debe mostrar tus valores y ninguna variable vacía de más).
- **Fotos y documentos** viven en el volumen Docker `uploads` (`/data/uploads` dentro del contenedor) y sobreviven a `docker compose up --build` y a recrear la API. **`docker compose down -v` borra los volúmenes, incluidas las fotos y la base de datos: no lo uses en producción.**
- **Zona horaria:** el API corre en hora de Bogotá. Además del `-Duser.timezone=America/Bogota` del `Dockerfile` y el `TZ` del compose, la aplicación fija la zona al arrancar (variable opcional `APP_ZONA_HORARIA`, por defecto `America/Bogota`), así que `LocalDate.now()`/`YearMonth.now()` no dependen de cómo se lance, igual que la base. Los sellos de hora (auditoría, consentimientos, pagos, movimientos) se guardan en esa hora. Lo guardado **antes** de este cambio quedó en UTC (5 horas adelantado): no se migra; toma como fecha de corte el día del despliegue. Comprobación: `docker compose exec api date` debe mostrar hora de Bogotá.
- **Respaldo:** `ops/backup.sh` cubre solo la base de datos; las fotos del volumen `uploads` las respalda `ops/backup_uploads.sh` (ver `GUIA_OPERACION.md`).

## Variables útiles
Los clubes que se crean desde ahora **nacen exigiendo consentimiento de salud** (antes de guardar historial médico o lesiones hay que registrar la autorización del titular); su administrador puede desactivarlo en *Consentimientos*, y volver a activarlo cuando no queden pendientes. Los clubes anteriores no cambian. `CONSENTIMIENTOS_EXIGIR_SALUD=true` lo fuerza para todos.

`LOG_LEVEL_APP=DEBUG` (temporal), `CONSENTIMIENTOS_EXIGIR_SALUD=true` (cuando el reporte `/api/consentimientos/pendientes` esté en cero), `JWT_EXPIRATION_MS`.

## Seguridad básica
- No publiques el puerto 3306. El compose ya lo evita.
- `.env` solo con permisos de tu usuario (`chmod 600`).
- Actualiza el sistema operativo y las imágenes periódicamente.
