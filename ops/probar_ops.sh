#!/usr/bin/env bash
# Pruebas de los propios scripts de ops/ (respaldos, vigilante, alertas, prueba de restauracion).
# No necesita MySQL, Docker ni red: usa mysqldump, rclone, mysql y curl FALSOS que simulan los fallos reales
# (un rclone caido, un webhook que responde 401, un DROP que no borra...). Cada caso que se corrigio en la revision
# de ops/ (copia externa que fallaba en silencio, alertas perdidas, problemas nuevos sin avisar...) tiene aqui su prueba.
#
#   ops/probar_ops.sh                 # local; las pruebas de cifrado se omiten si falta 'age'
#   EXIGIR_AGE=1 ops/probar_ops.sh    # en el CI: sin 'age' falla en vez de omitir
set -uo pipefail
AQUI="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
RAIZ="$(mktemp -d)"
trap 'rm -rf "$RAIZ"' EXIT
BIN="$RAIZ/bin"; CURL_FALSO="$RAIZ/curl_falso"
mkdir -p "$BIN" "$CURL_FALSO"
PASAN=0; FALLAN=0; OMITIDAS=0

# ---------------------------------------------------------------- utilidades de prueba
prueba() {            # prueba "descripcion" comando-que-debe-salir-0 [args...]
  local d="$1"; shift
  if "$@"; then PASAN=$((PASAN + 1)); echo "ok     $d"; else FALLAN=$((FALLAN + 1)); echo "FALLA  $d"; fi
}
omitir() { OMITIDAS=$((OMITIDAS + 1)); echo "omite  $1"; }
igual()       { [ "$1" = "$2" ]; }
distinto()    { [ "$1" != "$2" ]; }
contiene()    { [[ "$1" == *"$2"* ]]; }
no_contiene() { [[ "$1" != *"$2"* ]]; }
existe()      { [ -e "$1" ]; }
no_existe()   { [ ! -e "$1" ]; }
hay_archivo() { compgen -G "$1" >/dev/null; }          # hay_archivo "ruta/patron*"
cuenta() { grep -c "$2" <<<"$1" || true; }              # cuantas lineas de $1 contienen $2

# correr VAR=valor ... script args  ->  deja SALIDA (stdout+stderr) y CODIGO. Entorno limpio: solo lo que se indica.
correr() {
  SALIDA="$(env -i PATH="$BIN:$PATH" HOME="$RAIZ" "$@" 2>&1)"; CODIGO=$?
}
carpeta() { rm -rf "$1"; mkdir -p "$1"; }

# ---------------------------------------------------------------- herramientas falsas
cat > "$BIN/mysqldump" <<'EOF'
#!/usr/bin/env bash
echo "-- volcado falso"; head -c 20000 /dev/urandom | base64
EOF
cat > "$BIN/rclone" <<'EOF'
#!/usr/bin/env bash
# rclone falso: $1=copy $2=archivo $3=destino
[ "${RCLONE_FALLA:-0}" = 1 ] && { echo "rclone (falso): error simulado en $2" >&2; exit 1; }
[ "${RCLONE_FALLA_SHA:-0}" = 1 ] && [[ "$2" == *.sha256 ]] && { echo "rclone (falso): error simulado en $2" >&2; exit 1; }
exit 0
EOF
cat > "$BIN/mysql" <<'EOF'
#!/usr/bin/env bash
# mysql falso: responde a las consultas de probar_restauracion.sh. FAKE_QUEDAN=1 simula un DROP que no borra la base.
consulta=""; prev=""
for a in "$@"; do [ "$prev" = "-e" ] && consulta="$a"; prev="$a"; done
if [ -z "$consulta" ]; then cat >/dev/null; exit "${FAKE_CARGA_RC:-0}"; fi   # carga del volcado por stdin
case "$consulta" in
  *information_schema.schemata*) echo "${FAKE_QUEDAN:-0}" ;;
  *information_schema.tables*)   echo 60 ;;
  *"success = 0"*)               echo 0 ;;
  *"MAX(CAST(version"*)          echo 58 ;;
  *.clubes*)                     echo 2 ;;
  "DROP DATABASE"*)              ;;
  *)                             echo 5 ;;
esac
exit 0
EOF
cat > "$CURL_FALSO/curl" <<'EOF'
#!/usr/bin/env bash
# curl falso: anota lo que recibe. FAKE_CURL_HTTP=401 simula que el servicio responde con ese error, que curl solo
# convierte en fallo (codigo 22) si se uso --fail, igual que el curl real.
echo "$@" > "$CURL_ARGS"
prev=""
for a in "$@"; do
  [ "$prev" = "-d" ] && printf '%s' "$a" > "$CURL_BODY"
  [ "$a" = "-K" ] && cat > "$CURL_STDIN"
  prev="$a"
done
if [ -n "${FAKE_CURL_HTTP:-}" ]; then
  for a in "$@"; do [ "$a" = "--fail" ] && { echo "curl: (22) The requested URL returned error: $FAKE_CURL_HTTP" >&2; exit 22; }; done
fi
exit 0
EOF
chmod +x "$BIN"/* "$CURL_FALSO/curl"

# ---------------------------------------------------------------- 1) backup.sh
echo "== backup.sh (copia fuera del servidor)"
BK="$RAIZ/bk"; BASE=(BACKUP_DIR="$BK" DB_NAME=app DB_USER=u DB_PASSWORD=p BACKUP_ALLOW_PLAINTEXT=1)
carpeta "$BK"; correr "${BASE[@]}" "$AQUI/backup.sh"
prueba "sin RCLONE_REMOTE: termina bien" igual "$CODIGO" 0
prueba "sin RCLONE_REMOTE: no deja sello de copia externa" no_existe "$BK/ultima_copia_externa_base.txt"

carpeta "$BK"; correr "${BASE[@]}" RCLONE_REMOTE=remoto:x "$AQUI/backup.sh"
prueba "rclone OK: termina bien" igual "$CODIGO" 0
prueba "rclone OK: deja el sello de copia externa" existe "$BK/ultima_copia_externa_base.txt"

carpeta "$BK"; correr "${BASE[@]}" RCLONE_REMOTE=remoto:x RCLONE_FALLA=1 "$AQUI/backup.sh"
prueba "rclone FALLA: el script termina con error (antes decia OK y salia 0)" distinto "$CODIGO" 0
prueba "rclone FALLA: avisa de la copia que no llego" contiene "$SALIDA" "FALLO la copia FUERA del servidor"
prueba "rclone FALLA: conserva el respaldo local" hay_archivo "$BK/app_*.sql.gz"
prueba "rclone FALLA: no deja el sello de copia externa" no_existe "$BK/ultima_copia_externa_base.txt"

carpeta "$BK"; correr "${BASE[@]}" RCLONE_REMOTE=remoto:x RCLONE_FALLA_SHA=1 "$AQUI/backup.sh"
prueba "rclone falla solo en el .sha256 (segunda orden): tambien es error" distinto "$CODIGO" 0
prueba "rclone falla solo en el .sha256: no deja el sello" no_existe "$BK/ultima_copia_externa_base.txt"

carpeta "$BK"; correr BACKUP_DIR="$BK" DB_NAME=app DB_USER=u DB_PASSWORD=p "$AQUI/backup.sh"
prueba "sin clave age ni BACKUP_ALLOW_PLAINTEXT: el respaldo FALLA (cifrado obligatorio)" distinto "$CODIGO" 0
prueba "sin clave age: dice que falta BACKUP_AGE_RECIPIENT" contiene "$SALIDA" "falta BACKUP_AGE_RECIPIENT"
prueba "sin clave age: no deja ningun respaldo en claro" no_existe "$BK/app_*.sql.gz"

# ---------------------------------------------------------------- 2) backup_uploads.sh
echo "== backup_uploads.sh"
UP="$RAIZ/up"; carpeta "$UP"; echo foto > "$UP/a.jpg"
carpeta "$BK"; correr BACKUP_DIR="$BK" UPLOADS_DIR="$UP" BACKUP_ALLOW_PLAINTEXT=1 RCLONE_REMOTE=remoto:x RCLONE_FALLA=1 "$AQUI/backup_uploads.sh"
prueba "fotos, rclone FALLA: termina con error" distinto "$CODIGO" 0
prueba "fotos, rclone FALLA: avisa" contiene "$SALIDA" "FALLO la copia FUERA del servidor"
prueba "fotos, rclone FALLA: conserva el respaldo local" hay_archivo "$BK/uploads_*.tar.gz"
prueba "fotos, rclone FALLA: no deja sello" no_existe "$BK/ultima_copia_externa_fotos.txt"
carpeta "$BK"; correr BACKUP_DIR="$BK" UPLOADS_DIR="$UP" BACKUP_ALLOW_PLAINTEXT=1 RCLONE_REMOTE=remoto:x "$AQUI/backup_uploads.sh"
prueba "fotos, rclone OK: termina bien y deja el sello" igual "$CODIGO$(existe "$BK/ultima_copia_externa_fotos.txt" && echo si)" "0si"

carpeta "$BK"; correr BACKUP_DIR="$BK" UPLOADS_DIR="$UP" "$AQUI/backup_uploads.sh"
prueba "fotos sin clave age ni BACKUP_ALLOW_PLAINTEXT: FALLA (cifrado obligatorio)" distinto "$CODIGO" 0

# ---------------------------------------------------------------- 3) cifrado (solo con age)
echo "== cifrado con age"
if command -v age >/dev/null 2>&1 && command -v age-keygen >/dev/null 2>&1; then
  age-keygen -o "$RAIZ/llave.txt" >/dev/null 2>&1
  PUB="$(grep -o 'age1[0-9a-z]*' "$RAIZ/llave.txt" | head -n1)"
  carpeta "$BK"; correr BACKUP_DIR="$BK" DB_NAME=app DB_USER=u DB_PASSWORD=p BACKUP_AGE_RECIPIENT="$PUB" "$AQUI/backup.sh"
  prueba "respaldo cifrado: termina bien y genera .age" igual "$CODIGO$(hay_archivo "$BK/app_*.sql.gz.age" && echo si)" "0si"
  ARCHIVO="$(ls "$BK"/app_*.sql.gz.age)"
  prueba "respaldo cifrado: con la llave se recupera el contenido original" contiene "$(age -d -i "$RAIZ/llave.txt" "$ARCHIVO" | gunzip -c | head -n1)" "volcado falso"
else
  if [ "${EXIGIR_AGE:-0}" = 1 ]; then prueba "age esta instalado (EXIGIR_AGE=1)" false; else omitir "cifrado: falta 'age'"; fi
fi

# ---------------------------------------------------------------- 4) verificar_salud.sh
echo "== verificar_salud.sh"
echo '{"status":"UP"}' > "$RAIZ/salud_up.json"; echo '{"status":"DOWN"}' > "$RAIZ/salud_down.json"
VB="$RAIZ/vb"; EST="$RAIZ/estado"
vigilar() {   # vigilar salud.json [VAR=valor ...]
  local salud="$1"; shift
  correr BACKUP_DIR="$VB" DB_NAME=app ESTADO_DIR="$EST" DISCO_MAX_PCT=101 HEALTH_URL="file://$RAIZ/$salud" "$@" "$AQUI/verificar_salud.sh"
}
alertas() { cuenta "$SALIDA" "^ALERTA: .*PROBLEMAS DETECTADOS"; }
sano() { carpeta "$VB"; carpeta "$EST"; touch "$VB/app_20260101_020000.sql.gz"; echo "$(date '+%F %T') OK x tablas=60" > "$VB/ultima_prueba_restauracion.txt"; }

sano; vigilar salud_up.json
prueba "todo sano: sale 0" igual "$CODIGO" 0
sano; vigilar salud_up.json RCLONE_REMOTE=x:
prueba "RCLONE_REMOTE sin ninguna copia externa registrada: es problema" igual "$CODIGO$(contiene "$SALIDA" 'copia FUERA' && echo si)" "1si"
echo "$(date '+%F %T') OK" > "$VB/ultima_copia_externa_base.txt"; vigilar salud_up.json RCLONE_REMOTE=x:
prueba "con la copia externa al dia: sale 0" igual "$CODIGO" 0
touch -d '3 days ago' "$VB/ultima_copia_externa_base.txt"; vigilar salud_up.json RCLONE_REMOTE=x:
prueba "copia externa de hace 3 dias: es problema y dice las horas" igual "$CODIGO$(contiene "$SALIDA" 'horas (maximo' && echo si)" "1si"
sano; touch "$VB/uploads_20260101_024500.tar.gz"; echo "$(date '+%F %T') OK" > "$VB/ultima_copia_externa_base.txt"
vigilar salud_up.json RCLONE_REMOTE=x: BACKUP_UPLOADS=1
prueba "BACKUP_UPLOADS=1 sin copia externa de las fotos: es problema" igual "$CODIGO$(contiene "$SALIDA" 'fotos y documentos' && echo si)" "1si"

# alertas: un problema NUEVO se avisa enseguida; el mismo no se repite; las cifras que se mueven no cuentan como nuevo
sano; vigilar salud_down.json
prueba "la API cae: 1 alerta" igual "$(alertas)" 1
vigilar salud_down.json
prueba "mismo problema 5 minutos despues: no se repite" igual "$(alertas)" 0
vigilar salud_down.json RCLONE_REMOTE=x:
prueba "aparece un problema NUEVO: se avisa de inmediato (antes quedaba callado una hora)" igual "$(alertas)" 1
touch -d '3 days ago' "$VB/ultima_copia_externa_base.txt"; vigilar salud_down.json RCLONE_REMOTE=x:; A1="$(alertas)"
touch -d '4 days ago' "$VB/ultima_copia_externa_base.txt"; vigilar salud_down.json RCLONE_REMOTE=x:
prueba "solo cambia una cifra (72 -> 96 horas): no es un problema nuevo, sin alerta" igual "$A1$(alertas)" "10"
vigilar salud_up.json RCLONE_REMOTE=x:
prueba "se arregla la API pero sigue la copia: avisa con lo que queda pendiente" igual "$(alertas)" 1
ESTADO_ARCHIVO="$EST/cheermanager_salud.estado"
printf '%s\n%s\n' "$(( $(date +%s) - 3700 ))" "$(sed -n 2p "$ESTADO_ARCHIVO")" > "$ESTADO_ARCHIVO"; vigilar salud_up.json RCLONE_REMOTE=x:
prueba "pasada la hora con los mismos problemas: se repite el aviso" igual "$(alertas)" 1
echo "$(( $(date +%s) - 600 ))" > "$ESTADO_ARCHIVO"; vigilar salud_up.json RCLONE_REMOTE=x:
prueba "archivo de estado con el formato anterior (solo la hora): sin alerta falsa" igual "$(alertas)" 0
prueba "archivo de estado con el formato anterior: se completa con la huella" igual "$(wc -l < "$ESTADO_ARCHIVO")" 2

# ---------------------------------------------------------------- 5) alertar.sh
echo "== alertar.sh"
export CURL_ARGS="$RAIZ/curl.args" CURL_BODY="$RAIZ/curl.body" CURL_STDIN="$RAIZ/curl.stdin"
alerta() {    # alerta "mensaje" [VAR=valor ...]
  local m="$1"; shift
  : > "$CURL_ARGS"; : > "$CURL_BODY"; : > "$CURL_STDIN"
  SALIDA="$(env -i PATH="$CURL_FALSO:$BIN:$PATH" HOME="$RAIZ" CURL_ARGS="$CURL_ARGS" CURL_BODY="$CURL_BODY" CURL_STDIN="$CURL_STDIN" "$@" "$AQUI/alertar.sh" "$m" 2>&1)"; CODIGO=$?
}
json_valido() { python3 -c 'import json,sys; json.load(open(sys.argv[1], encoding="utf-8"))' "$1" 2>/dev/null; }
HOOK='https://hooks.ejemplo.test/T000/SECRETO-DEL-WEBHOOK'
if command -v python3 >/dev/null 2>&1; then
  alerta 'con "comillas", \barra\, acentos (restauración, niños)' ALERTA_WEBHOOK_URL="$HOOK"
  prueba "mensaje con comillas, barras y acentos: JSON valido" json_valido "$CURL_BODY"
  alerta "$(printf 'varias\nlineas')" ALERTA_WEBHOOK_URL="$HOOK"
  prueba "mensaje de varias lineas: JSON valido" json_valido "$CURL_BODY"
  alerta "$(printf 'con\ttabulador y\rretorno')" ALERTA_WEBHOOK_URL="$HOOK"
  prueba "mensaje con tabulador y retorno de carro: JSON valido (antes el webhook lo rechazaba)" json_valido "$CURL_BODY"
  alerta $'con byte de control \x01 y UTF-8 invalido \xff\xfe' ALERTA_WEBHOOK_URL="$HOOK"
  prueba "mensaje con bytes de control o UTF-8 invalido: JSON valido" json_valido "$CURL_BODY"
else
  omitir "alertar.sh JSON: falta python3"
fi
alerta "prueba" ALERTA_WEBHOOK_URL="$HOOK"
prueba "webhook: la URL secreta NO va en los argumentos de curl (se veria con ps)" no_contiene "$(cat "$CURL_ARGS")" "SECRETO-DEL-WEBHOOK"
prueba "webhook: la URL llega a curl por su configuracion (stdin)" contiene "$(cat "$CURL_STDIN")" "SECRETO-DEL-WEBHOOK"
prueba "webhook: curl se usa con --fail" contiene "$(cat "$CURL_ARGS")" "--fail"
alerta "prueba" ALERTA_WEBHOOK_URL="$HOOK" FAKE_CURL_HTTP=401
prueba "webhook que responde 401: lo dice (antes salia en silencio)" contiene "$SALIDA" "No se pudo enviar la alerta al webhook"
prueba "webhook que responde 401: alertar.sh nunca falla al que lo llama" igual "$CODIGO" 0
alerta "prueba" ALERTA_TELEGRAM_TOKEN="123456:TOKEN-SECRETO" ALERTA_TELEGRAM_CHAT_ID=99
prueba "Telegram: el token NO va en los argumentos de curl" no_contiene "$(cat "$CURL_ARGS")" "TOKEN-SECRETO"
prueba "Telegram: el token llega a curl por su configuracion (stdin)" contiene "$(cat "$CURL_STDIN")" "TOKEN-SECRETO/sendMessage"
alerta "prueba" ALERTA_TELEGRAM_TOKEN="123456:TOKEN-SECRETO" ALERTA_TELEGRAM_CHAT_ID=99 FAKE_CURL_HTTP=401
prueba "Telegram que responde 401: lo dice" contiene "$SALIDA" "No se pudo enviar la alerta a Telegram"

# ---------------------------------------------------------------- 6) probar_restauracion.sh
echo "== probar_restauracion.sh"
PB="$RAIZ/pb"
respaldo_valido() { carpeta "$PB"; echo "-- volcado falso" | gzip -c > "$PB/app_20260101_020000.sql.gz"; (cd "$PB" && sha256sum app_20260101_020000.sql.gz > app_20260101_020000.sql.gz.sha256); }
restauracion() { correr BACKUP_DIR="$PB" DB_NAME=app DB_USER=u DB_PASSWORD=p DB_HOST=127.0.0.1 "$@" "$AQUI/probar_restauracion.sh"; }
respaldo_valido; restauracion
prueba "restauracion completa con la base de prueba borrada: sale 0" igual "$CODIGO" 0
prueba "restauracion completa: deja los dos sellos" igual "$(existe "$PB/ultima_prueba_restauracion.txt" && existe "$PB/ultima_restauracion_completa.txt" && echo si)" si
prueba "restauracion completa: no avisa de base sobrante" no_contiene "$SALIDA" "NO pudo borrar"
respaldo_valido; restauracion FAKE_QUEDAN=1
prueba "si la base de prueba NO se pudo borrar: avisa (tiene una copia de los datos)" contiene "$SALIDA" "NO pudo borrar la base de prueba"
respaldo_valido; printf 'X' | dd of="$PB/app_20260101_020000.sql.gz" bs=1 seek=20 conv=notrunc 2>/dev/null; restauracion
prueba "respaldo alterado: la prueba falla y avisa" igual "$CODIGO$(contiene "$SALIDA" 'ALERTA' && echo si)" "1si"
prueba "respaldo alterado: el sello queda en FALLO" contiene "$(cat "$PB/ultima_prueba_restauracion.txt")" "FALLO"

# ---------------------------------------------------------------- resumen
echo
echo "$PASAN pruebas ok, $FALLAN fallan, $OMITIDAS omitidas"
[ "$FALLAN" -eq 0 ]
