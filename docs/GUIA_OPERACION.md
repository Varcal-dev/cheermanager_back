# Guía de operación (producción)

Qué corre solo, cómo te enteras de que algo falló y cómo recuperarte. Pensada para un servidor único con Docker (ver `GUIA_DESPLIEGUE.md`).

## 1. Lo que corre solo

| Qué | Cuándo | Script | Si falla |
|---|---|---|---|
| Respaldo de la base (con suma de verificación y copia externa opcional) | Diario 2:30 | `ops/backup.sh` | Alerta inmediata |
| Respaldo de fotos y documentos (volumen `uploads`, cifrado) | Diario 2:45 | `ops/backup_uploads.sh` | Alerta inmediata |
| Prueba de restauración en una base aparte | Día 1 de cada mes | `ops/probar_restauracion.sh` | Alerta inmediata |
| Vigilante: API viva, respaldo reciente (base y, con `BACKUP_UPLOADS=1`, fotos), **copia fuera del servidor** (con `RCLONE_REMOTE`), prueba reciente, disco | Cada 5 min | `ops/verificar_salud.sh` | Alerta; un problema **nuevo** se avisa enseguida, el mismo se repite cada 60 min; aviso al recuperarse |
| Limpieza de tokens revocados vencidos | Cada hora (dentro del API) | automático | Queda en el log |

Los scripts de `ops/` se guardan en Git con permiso de ejecución (modo 100755) y el CI falla si alguno lo pierde: el cron los llama directo y, sin ese permiso, responde "Permission denied" y **no corre ningún respaldo**. Comprueba en el servidor con `ls -l /opt/cheermanager/back/ops/*.sh` (deben empezar por `-rwxr-xr-x`). Si no, `chmod +x ops/*.sh`. Si desarrollas en Windows y agregas un script nuevo, marca el permiso antes de subirlo: `git update-index --chmod=+x ops/nuevo.sh`. Si tras un `git pull` Git se queja de un cambio de modo local, `git checkout -- ops/` y vuelve a hacer el pull.

El crontab de ejemplo está en `ops/crontab.ejemplo`. Las claves y variables `ALERTA_*` van en un archivo con permisos 600 (por ejemplo `/etc/cheermanager/ops.env`), nunca en el repositorio.

**`ops.env` lo carga el shell** (`. archivo`), no es un `.env` común: todo valor con `$`, `&`, `;`, `#` o espacios debe ir entre **comillas simples** (`DB_PASSWORD='Ab$cd&ef'`). Sin ellas la clave llega vacía o corrupta y un `;` dentro de ella ejecutaría un comando. Una clave que contenga una comilla simple no se puede escribir así: elige otra.

**Copia fuera del servidor.** Si `RCLONE_REMOTE` está definido, un `rclone` que falla ya no pasa inadvertido: el respaldo local se conserva, se avisa por el canal de alertas y el script termina con error. Cuando la copia llega, los respaldos escriben `ultima_copia_externa_base.txt` (y `_fotos.txt`) en `BACKUP_DIR`, y el vigilante avisa si ese sello falta o tiene más de `MAX_BACKUP_HORAS`. *Al activar esto por primera vez el sello aún no existe: el vigilante avisará una vez y se calla en cuanto termine el próximo respaldo nocturno.*

## 2. Alertas

`ops/alertar.sh` avisa por **Telegram** o por un **webhook** (Slack, Discord, Mattermost). Mientras no haya correo (SMTP) este es el canal.

Telegram, 5 minutos: habla con `@BotFather`, crea un bot y copia el token; escríbele un mensaje al bot; abre `https://api.telegram.org/bot<TOKEN>/getUpdates` y copia el `chat.id`. Luego en `ops.env`:

```
ALERTA_TELEGRAM_TOKEN=123456:ABC...
ALERTA_TELEGRAM_CHAT_ID=987654321
```

Prueba: `set -a; . /etc/cheermanager/ops.env; set +a; ops/alertar.sh "prueba"`. Debe llegarte el mensaje.

**Vigilancia desde fuera.** El vigilante interno no te avisa si el servidor entero se cae. Crea un monitor gratuito (UptimeRobot, Better Stack) que consulte cada minuto `https://api.tudominio.com/actuator/health` y espere `"status":"UP"`, con aviso a tu teléfono.

## 3. Cuánto se puede perder y cuánto se tarda

- **Pérdida máxima (RPO):** hasta 24 horas de datos (el respaldo es diario). Si necesitas menos, sube la frecuencia del respaldo (ej. cada 6 horas); la base es pequeña.
- **Tiempo de recuperación (RTO):** con el servidor sano, unos 30 minutos. Con servidor perdido: lo que tardes en levantar uno nuevo con Docker (≈1 hora) más la restauración.
- Los respaldos **solo en el mismo servidor no protegen** de perder el servidor. Configura `RCLONE_REMOTE` (rclone hacia Google Drive, S3, Backblaze…) para copiar cada respaldo fuera.

### Usuario de MySQL para los respaldos

`backup.sh` y `probar_restauracion.sh` se conectan con un usuario propio (`DB_USER`/`DB_PASSWORD` de `ops.env`), no con el de la aplicación ni con `root`. Los permisos que exige `mysqldump` con las opciones que usamos (`--single-transaction --routines --triggers --events`) son, según su manual:

```sql
CREATE USER 'backup'@'localhost' IDENTIFIED BY '<clave larga y distinta de la de la app>';
-- Leer todo para el respaldo. PROCESS lo pide mysqldump 8.0.21+ para volcar los tablespaces
-- (alternativa: quitar PROCESS y agregar --no-tablespaces a mysqldump).
GRANT SELECT, SHOW VIEW, TRIGGER, EVENT, PROCESS ON *.* TO 'backup'@'localhost';
-- Solo para la prueba mensual: crear y borrar la base temporal <DB_NAME>_restore_test.
GRANT ALL PRIVILEGES ON `cheermanager\_restore\_test`.* TO 'backup'@'localhost';
```

Compruébalo con `SHOW GRANTS FOR 'backup'@'localhost';` y, sobre todo, **ejecutando `ops/backup.sh` y `ops/probar_restauracion.sh` una vez a mano**. Si la prueba falla con *Access denied; you need (at least one of) the SUPER or SET_USER_ID privilege(s)*, el volcado trae vistas o rutinas con `DEFINER` de otro usuario: concede `SET_USER_ID` al usuario `backup` solo en el servidor de pruebas o usa el mismo usuario que las creó. *Estos permisos están tomados del manual de MySQL; no los hemos podido probar contra tu servidor.*

La prueba de restauración borra la base temporal al terminar y **comprueba que ya no exista**: contiene una copia completa de los datos (incluidos los de menores). Si no pudo borrarla, avisa para que la elimines a mano.

### Respaldo de fotos y documentos

Las fotos y documentos viven en el volumen Docker `uploads`, que el respaldo de la base **no** incluye. `ops/backup_uploads.sh` los empaqueta desde el contenedor `api` (`docker compose exec`), los cifra con las mismas claves públicas de age y deja `uploads_<fecha>.tar.gz.age` con su `.sha256` en `BACKUP_DIR`, con la misma rotación y copia externa (`RCLONE_REMOTE`) que la base. Reglas que conviene saber:

- Es un respaldo **completo** cada día, no incremental: el espacio crece con la cantidad de fotos (≈ tamaño total × `KEEP_DAYS`). Revisa el disco y el destino externo.
- El usuario del cron debe poder usar Docker, y el contenedor `api` debe estar en marcha; si no, el respaldo falla y avisa. `docker compose` lee el `.env` de la carpeta del repo para interpolar el archivo, así que ese `.env` debe existir allí.
- Activa `BACKUP_UPLOADS=1` en `ops.env` para que el vigilante avise si el respaldo falta o tiene más de `MAX_BACKUP_HORAS`.
- Restaurar: `BACKUP_AGE_IDENTITY=/ruta/llave.txt ops/restore_uploads.sh uploads_<fecha>.tar.gz.age` (comprueba que el archivo se puede leer completo antes de escribir, y no borra lo que ya exista). Con `UPLOADS_DIR=/carpeta` extrae en una carpeta, útil para revisar el contenido en tu computador.
- Como con la base, la restauración **completa** de este respaldo exige la llave privada, que no está en el servidor: pruébala a mano de vez en cuando.

### Cifrado de los respaldos

El respaldo contiene **todos los clubes**: datos de menores, salud, finanzas y hashes de contraseñas. Por eso sale **cifrado con [age](https://github.com/FiloSottile/age)** y con clave **pública**: el servidor solo puede *cifrar*; **descifrar exige la llave privada, que vive fuera del servidor**. Así, quien robe el disco o acceda a la copia en la nube no puede leerlo.

**Configuración (una sola vez):**

1. En el servidor: `sudo apt install age`.
2. En **tu computador** (no en el servidor): `age-keygen -o llave-respaldos.txt`. Imprime la clave pública (`age1...`).
3. Guarda `llave-respaldos.txt` en **al menos dos sitios distintos y seguros** (gestor de contraseñas + una copia impresa guardada bajo llave). **Si se pierde, los respaldos cifrados no se pueden recuperar.** Opcional y recomendable: genera una segunda llave (otra persona de confianza o caja fuerte) y pon **ambas** claves públicas.
4. En `ops.env` del servidor: `BACKUP_AGE_RECIPIENT=age1...` (varias separadas por espacio). **Solo claves públicas**; el script rechaza cualquier otra cosa.
5. Ejecuta `ops/backup.sh` a mano: debe terminar en `OK (cifrado): ...sql.gz.age`.
6. Restauración de ensayo **completa**, con la llave, antes de confiar en el sistema (ver abajo).
7. Cuando el primer respaldo cifrado esté bien, **borra los `.sql.gz` en claro** que queden en el servidor y en `RCLONE_REMOTE` (los anteriores al cambio).

**Reglas que aplica el script:**
- Sin `BACKUP_AGE_RECIPIENT` el respaldo **falla y avisa** (con o sin `RCLONE_REMOTE`): la base y las fotos contienen datos de menores y de salud y no se guardan en claro. Solo `BACKUP_ALLOW_PLAINTEXT=1` lo permite (pruebas o emergencia; deja una advertencia en el log). **Al actualizar:** define `BACKUP_AGE_RECIPIENT` en `/etc/cheermanager/ops.env` antes de la siguiente corrida del cron, o el respaldo de esa noche fallará.
- Sin clave y sin `RCLONE_REMOTE` sigue funcionando como antes, con una advertencia en el log.
- El archivo se publica solo si queda válido; un fallo a medias no deja un respaldo truncado.

**La prueba mensual automática es PARCIAL** (suma de verificación y formato; el sello dice `PARCIAL`, no `OK`), porque no tiene la llave. Eso **no** demuestra que el respaldo se pueda restaurar. Por eso, **cada trimestre** haz una restauración completa a mano en tu computador o en un servidor temporal, con una base MySQL vacía de prueba:

```bash
# Copia antes el último respaldo (.sql.gz.age) y su .sha256 a esa máquina.
BACKUP_AGE_IDENTITY=~/llave-respaldos.txt DB_NAME=cheermanager DB_USER=... DB_PASSWORD=... \
  RESTORE_DB=cheermanager_restore_test BACKUP_DIR=./copia ./ops/probar_restauracion.sh ./copia/cheermanager_FECHA.sql.gz.age
```

**Después, regístralo en el servidor** (si no, el vigilante no puede saber que lo hiciste): `BACKUP_DIR=/var/backups/cheermanager ./ops/registrar_restauracion_completa.sh base "restauré cheermanager_FECHA en mi PC"`. Para las fotos, igual con `fotos` tras probar `ops/restore_uploads.sh`. Si pasan `MAX_RESTAURACION_COMPLETA_DIAS` días (100 por defecto) sin ese registro y el último respaldo está cifrado, `verificar_salud.sh` avisa con el comando exacto. **Al activar esto en un servidor que nunca hizo la prueba completa, la alerta saltará de inmediato: es lo esperado; haz la prueba y regístrala.**

Debe terminar en `PRUEBA DE RESTAURACION OK`. Anota la fecha.

## 4. Recuperarse de un desastre (restaurar en producción)

1. Avisa a los clubes que el sistema está en mantenimiento.
2. `docker compose stop api` (la base sigue arriba).
3. Elige el respaldo más reciente bueno (`ls -lt /var/backups/cheermanager`). Verifica su suma: `sha256sum -c archivo.sql.gz.age.sha256` (o `archivo.sql.gz.sha256` si no está cifrado).
4. Restaura en una base **nueva** (no sobre la dañada) con `ops/restore.sh`: `DB_NAME=cheermanager_nueva ... ops/restore.sh archivo.sql.gz`. Si el respaldo es `.sql.gz.age`, necesitas tu llave privada: `BACKUP_AGE_IDENTITY=/ruta/llave-respaldos.txt DB_NAME=cheermanager_nueva ... ops/restore.sh archivo.sql.gz.age` (**ten la llave a mano antes de que ocurra el desastre**).
5. Comprueba: `SELECT COUNT(*) FROM clubes;` y `SELECT MAX(version) FROM flyway_schema_history;`.
6. Cambia `DB_URL` del API a la base nueva (o renombra las bases) y `docker compose up -d api`. Flyway aplica lo que falte.
7. Revisa `curl http://127.0.0.1:8081/actuator/health` y entra con un usuario de prueba.
8. Anota qué pasó y cuántas horas de datos se perdieron: los clubes deben reconstruirlas (por ejemplo asistencias o pagos de ese lapso).

9. Fotos y documentos: con el volumen vacío o nuevo, restaura el último `uploads_*.tar.gz.age` con `ops/restore_uploads.sh` (ver "Respaldo de fotos y documentos"). La base y las fotos se respaldan por separado: restaura ambas.

Esto se ensaya con `ops/probar_restauracion.sh` cada mes. **No esperes a un desastre para ver si funciona.**

## 5. Sesiones y tokens

- Cerrar sesión o renovar la sesión revoca el token. Desde la migración V14 la revocación **se guarda en la base** y sobrevive a reinicios (se guarda solo el SHA-256 del token).
- El front renueva la sesión solo mientras el usuario trabaja (cuando quedan menos de 30 minutos). Un usuario inactivo más de 60 minutos debe volver a entrar.
- Límite: el API consulta las revocaciones en memoria. Con **varias instancias** del API, cada una vería las revocaciones nuevas de las otras solo al reiniciar; si algún día escalas a varias instancias, esa consulta debe pasar a la base.
- Si sospechas que un token se filtró y necesitas invalidar **todas** las sesiones de inmediato: cambia `JWT_SECRET` y reinicia el API (todos tendrán que volver a entrar).

## 6. Integración continua (GitHub Actions)

Cada `push` y cada pull request ejecutan: back → `mvn verify` y construcción de la imagen Docker; revisión de los scripts de `ops/` (sintaxis, permiso de ejecución, shellcheck y `ops/probar_ops.sh`: pruebas de respaldos, vigilante y alertas con herramientas falsas que simulan un `rclone` caído, un webhook que rechaza el aviso, etc.; puedes correrlas tú con `ops/probar_ops.sh`); front → `tsc --noEmit` y `next build`. Activa la protección de la rama principal para exigir que estén en verde antes de unir.

## 7. Si hay un incidente de seguridad (plantilla)

1. **Contener:** revoca accesos (cambia `JWT_SECRET`, desactiva el usuario afectado, cierra puertos).
2. **Preservar:** guarda los logs (`docker compose logs api > incidente.log`) y un respaldo de la base antes de tocar nada.
3. **Evaluar:** qué datos, de qué clubes y de cuántas personas (hay datos de menores y de salud).
4. **Avisar:** a los clubes afectados (ellos son los responsables de los datos) y, con tu abogado, a la autoridad y a los titulares según corresponda. Define de antemano quién decide y en cuánto tiempo.
5. **Corregir y documentar:** causa, arreglo y qué cambia para que no se repita.

## 8. Lista antes de abrir a clubes reales

- [ ] HTTPS delante del API (Caddy/Nginx) y `CORS_ALLOWED_ORIGINS` con el dominio exacto.
- [ ] `ops.env` creado, crontab instalado y una alerta de prueba recibida.
- [ ] Un respaldo hecho, **copiado fuera del servidor** y una prueba de restauración en OK (`ultima_prueba_restauracion.txt`).
- [ ] Respaldos **cifrados** (`BACKUP_AGE_RECIPIENT`), llave privada guardada en **dos sitios** fuera del servidor y una restauración **completa** probada con ella.
- [ ] Respaldo de fotos y documentos funcionando (`BACKUP_UPLOADS=1`), cifrado y copiado fuera del servidor, y una restauración de prueba hecha con `ops/restore_uploads.sh`.
- [ ] Monitor externo configurado.
- [ ] CI en verde en `main`.
- [ ] Correo (SMTP) configurado — pendiente: se deja para los últimos ajustes.

## 9. Antes de desplegar la migración V47 (FIN-01: mensualidad única por periodo)

La migración `V47` crea un índice único `(club_id, inscripcion_id, periodo)` en `facturas`. **Si ya existen dos facturas del mismo mes para una inscripción, la migración se detiene** (no borra ni cambia nada) con un error que nombra `FIN01_HAY_FACTURAS_DUPLICADAS_REVISAR_ANTES_DE_MIGRAR`, y el API no arranca hasta resolverlo. Por eso, **antes de desplegar**, en la base de producción:

```sql
SELECT f.club_id, f.inscripcion_id, f.periodo, COUNT(*) AS cuantas,
       GROUP_CONCAT(CONCAT(f.id, ':', f.numero_factura, ':', IF(f.anulada = 1, 'anulada', 'vigente')) ORDER BY f.id) AS facturas
  FROM facturas f
 WHERE f.periodo IS NOT NULL AND f.inscripcion_id IS NOT NULL
 GROUP BY f.club_id, f.inscripcion_id, f.periodo
HAVING COUNT(*) > 1;
```

Si devuelve **0 filas**, despliega con tranquilidad. Si devuelve filas: revisa cada caso (¿cuál tiene pagos?), **anula la sobrante desde la app con su motivo** (no se borran facturas). OJO: una factura anulada sigue ocupando su periodo, así que el índice igual fallaría. Para cada caso hay que dejar **una sola** fila con ese `(inscripción, periodo)`; el arreglo de datos (p. ej. vaciar el `periodo` de la sobrante anulada y sin pagos) se hace a mano y con respaldo previo: escríbeme el caso y preparo el script. Haz un respaldo antes (sección 3).


## 10. Si una base aplicó la migración de «Únete» como V49

Durante un tiempo hubo **dos** migraciones `V49` y el API no arrancaba. La de «Únete» pasó a ser `V50__club_visible_en_unete.sql`; `V49` es `V49__cierres_ventas_externas.sql`. Antes de arrancar la versión corregida, en **cada** base (local y producción):

```sql
SELECT installed_rank, version, script, success FROM flyway_schema_history WHERE version = '49';
```

- **0 filas** o `script = V49__cierres_ventas_externas.sql`: no hay que hacer nada.
- `script = V49__club_visible_en_unete.sql`: haz un respaldo (sección 3), borra **solo esa fila** del historial y arranca el API. Flyway aplicará la V49 y la V50; las dos son re-ejecutables, así que la columna que ya existe no se toca.

```sql
DELETE FROM flyway_schema_history WHERE version = '49' AND script = 'V49__club_visible_en_unete.sql';
```

Cada número de versión se usa una sola vez: `VersionesDeMigracionTest` hace fallar la integración continua si dos archivos repiten número. Antes de crear una migración, actualiza tu rama y toma el siguiente número libre.
