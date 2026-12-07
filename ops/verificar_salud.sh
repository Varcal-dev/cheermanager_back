#!/usr/bin/env bash
# Vigilante: comprueba que el API responde, que hay un respaldo reciente, que se probo restaurarlo hace poco y que
# el disco no esta lleno. Avisa con ops/alertar.sh (no repite el mismo aviso antes de ALERTA_REPETIR_MIN minutos, avisa enseguida si cambia el conjunto de problemas y
# avisa cuando todo vuelve a la normalidad). Uso (cron cada 5 minutos):
#   BACKUP_DIR=/var/backups/cheermanager DB_NAME=cheermanager ./ops/verificar_salud.sh
# Variables: HEALTH_URL (http://127.0.0.1:8081/actuator/health) · MAX_BACKUP_HORAS (26) · MAX_PRUEBA_DIAS (40)
#            DISCO_MAX_PCT (85) · ALERTA_REPETIR_MIN (60) · ESTADO_DIR (/var/tmp)
#            BACKUP_UPLOADS=1 : tambien exige un respaldo reciente de fotos y documentos (ops/backup_uploads.sh),
#            con el mismo limite MAX_BACKUP_HORAS. Sin esta variable no se vigila.
#            RCLONE_REMOTE: si esta definido, exige que la ULTIMA copia FUERA del servidor (la que dejan backup.sh y
#            backup_uploads.sh en ultima_copia_externa_*.txt) tenga como maximo MAX_BACKUP_HORAS. Antes un remoto caido
#            o un token vencido pasaba sin que nadie se enterara.
#            MAX_RESTAURACION_COMPLETA_DIAS (100): con respaldos CIFRADOS la prueba automatica es solo PARCIAL; exige que
#            se haya registrado una restauracion COMPLETA (ops/registrar_restauracion_completa.sh) en ese plazo.
# Sale con 1 si encontro algun problema (util tambien para monitores externos).
set -uo pipefail
AQUI="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
HEALTH_URL="${HEALTH_URL:-http://127.0.0.1:8081/actuator/health}"
BACKUP_DIR="${BACKUP_DIR:-./backups}"; DB_NAME="${DB_NAME:-cheermanager}"
MAX_BACKUP_HORAS="${MAX_BACKUP_HORAS:-26}"; MAX_PRUEBA_DIAS="${MAX_PRUEBA_DIAS:-40}"
MAX_COMPLETA_DIAS="${MAX_RESTAURACION_COMPLETA_DIAS:-100}"
DISCO_MAX_PCT="${DISCO_MAX_PCT:-85}"; REPETIR_MIN="${ALERTA_REPETIR_MIN:-60}"
ESTADO_DIR="${ESTADO_DIR:-/var/tmp}"; ESTADO="$ESTADO_DIR/cheermanager_salud.estado"
PROBLEMAS=()

# 1) API viva
RESP="$(curl -sS -m 10 "$HEALTH_URL" 2>/dev/null || true)"
echo "$RESP" | grep -q '"status"[[:space:]]*:[[:space:]]*"UP"' || PROBLEMAS+=("El API no responde UP en $HEALTH_URL")

# 2) respaldo reciente
ULT="$(ls -1t "$BACKUP_DIR/${DB_NAME}"_*.sql.gz "$BACKUP_DIR/${DB_NAME}"_*.sql.gz.age 2>/dev/null | head -n1 || true)"
if [ -z "$ULT" ]; then
  PROBLEMAS+=("No hay ningun respaldo en $BACKUP_DIR")
else
  EDAD_H=$(( ( $(date +%s) - $(stat -c %Y "$ULT") ) / 3600 ))
  [ "$EDAD_H" -le "$MAX_BACKUP_HORAS" ] || PROBLEMAS+=("El ultimo respaldo tiene $EDAD_H horas (maximo $MAX_BACKUP_HORAS)")
fi

# 2b) respaldo reciente de fotos y documentos (solo si se activo BACKUP_UPLOADS=1)
if [ "${BACKUP_UPLOADS:-0}" = "1" ]; then
  ULTU="$(ls -1t "$BACKUP_DIR"/uploads_*.tar.gz "$BACKUP_DIR"/uploads_*.tar.gz.age 2>/dev/null | head -n1 || true)"
  if [ -z "$ULTU" ]; then
    PROBLEMAS+=("No hay ningun respaldo de fotos y documentos en $BACKUP_DIR (ops/backup_uploads.sh)")
  else
    EDAD_U=$(( ( $(date +%s) - $(stat -c %Y "$ULTU") ) / 3600 ))
    [ "$EDAD_U" -le "$MAX_BACKUP_HORAS" ] || PROBLEMAS+=("El ultimo respaldo de fotos y documentos tiene $EDAD_U horas (maximo $MAX_BACKUP_HORAS)")
  fi
fi

# 2c) copia FUERA del servidor (solo si hay RCLONE_REMOTE): el sello lo escriben los respaldos cuando rclone SI copio.
comprobar_copia_externa() {  # $1 = sello  $2 = etiqueta
  if [ ! -f "$1" ]; then
    PROBLEMAS+=("No hay constancia de ninguna copia FUERA del servidor de $2 (RCLONE_REMOTE esta definido; el sello se crea con el proximo respaldo que termine bien)")
  else
    EDAD_X=$(( ( $(date +%s) - $(stat -c %Y "$1") ) / 3600 ))
    [ "$EDAD_X" -le "$MAX_BACKUP_HORAS" ] || PROBLEMAS+=("La ultima copia FUERA del servidor de $2 tiene $EDAD_X horas (maximo $MAX_BACKUP_HORAS)")
  fi
}
if [ -n "${RCLONE_REMOTE:-}" ]; then
  comprobar_copia_externa "$BACKUP_DIR/ultima_copia_externa_base.txt" "la base de datos"
  if [ "${BACKUP_UPLOADS:-0}" = "1" ]; then
    comprobar_copia_externa "$BACKUP_DIR/ultima_copia_externa_fotos.txt" "las fotos y documentos"
  fi
fi

# 3) prueba de restauracion reciente y buena
SELLO="$BACKUP_DIR/ultima_prueba_restauracion.txt"
if [ ! -f "$SELLO" ]; then
  PROBLEMAS+=("Nunca se ha probado restaurar un respaldo (ejecuta ops/probar_restauracion.sh)")
else
  # PARCIAL = respaldo cifrado verificado sin la llave privada (que no esta en el servidor): no es un fallo.
  grep -qE ' (OK|PARCIAL) ' "$SELLO" || PROBLEMAS+=("La ultima prueba de restauracion fallo: $(cat "$SELLO")")
  EDAD_D=$(( ( $(date +%s) - $(stat -c %Y "$SELLO") ) / 86400 ))
  [ "$EDAD_D" -le "$MAX_PRUEBA_DIAS" ] || PROBLEMAS+=("La ultima prueba de restauracion tiene $EDAD_D dias (maximo $MAX_PRUEBA_DIAS)")
fi

# 3b) restauracion COMPLETA reciente. Con respaldos cifrados la prueba automatica es PARCIAL y ese sello pisa al OK
# anterior, asi que sin esto nadie se entera de que llevan meses sin restaurar de verdad. Solo se exige si el ultimo
# respaldo esta cifrado; con respaldos en claro la prueba automatica ya es completa.
exigir_completa() {  # $1 = archivo de respaldo mas reciente  $2 = sello  $3 = etiqueta  $4 = ejemplo de uso
  case "$1" in *.age) ;; *) return 0 ;; esac
  if [ ! -f "$2" ]; then
    PROBLEMAS+=("Nunca se registro una restauracion COMPLETA de $3 (los respaldos estan cifrados; la prueba automatica solo es parcial). Restaura uno con tu llave y registralo: $4")
  else
    EDAD_C=$(( ( $(date +%s) - $(stat -c %Y "$2") ) / 86400 ))
    [ "$EDAD_C" -le "$MAX_COMPLETA_DIAS" ] || PROBLEMAS+=("Hace $EDAD_C dias (maximo $MAX_COMPLETA_DIAS) que no se registra una restauracion COMPLETA de $3. Restaura uno con tu llave y registralo: $4")
  fi
}
exigir_completa "$ULT" "$BACKUP_DIR/ultima_restauracion_completa.txt" "la base de datos" "ops/registrar_restauracion_completa.sh base"
if [ "${BACKUP_UPLOADS:-0}" = "1" ] && [ -n "${ULTU:-}" ]; then
  exigir_completa "$ULTU" "$BACKUP_DIR/ultima_restauracion_fotos.txt" "las fotos y documentos" "ops/registrar_restauracion_completa.sh fotos"
fi

# 4) disco
for D in / "$BACKUP_DIR"; do
  [ -d "$D" ] || continue
  PCT="$(df -P "$D" | awk 'NR==2{gsub("%","",$5); print $5}')"
  [ -z "$PCT" ] || [ "$PCT" -lt "$DISCO_MAX_PCT" ] || PROBLEMAS+=("Disco de $D al ${PCT}% (maximo $DISCO_MAX_PCT%)")
done

mkdir -p "$ESTADO_DIR" 2>/dev/null || true
AHORA="$(date +%s)"
if [ "${#PROBLEMAS[@]}" -eq 0 ]; then
  if [ -f "$ESTADO" ]; then rm -f "$ESTADO"; "$AQUI/alertar.sh" "RECUPERADO: todo vuelve a la normalidad." || true; fi
  echo "OK"; exit 0
fi
TEXTO="$(printf -- '- %s\n' "${PROBLEMAS[@]}")"
echo "PROBLEMAS:"; echo "$TEXTO"
# Huella de los problemas SIN sus cifras (horas, porcentajes): cambia cuando aparece o desaparece un problema, no cuando
# solo se mueve un numero. Asi un problema NUEVO se avisa enseguida aunque ya se haya avisado de otro hace pocos minutos
# (antes quedaba callado hasta pasar ALERTA_REPETIR_MIN).
HUELLA="$(printf '%s\n' "${PROBLEMAS[@]}" | sed -E 's/[0-9]+/N/g' | sha256sum | cut -d' ' -f1)"
ULTIMO=0; HUELLA_PREVIA=""
if [ -f "$ESTADO" ]; then
  ULTIMO="$(sed -n 1p "$ESTADO" 2>/dev/null)"; HUELLA_PREVIA="$(sed -n 2p "$ESTADO" 2>/dev/null)"
  case "$ULTIMO" in ''|*[!0-9]*) ULTIMO=0 ;; esac
  # Archivo con el formato anterior (solo la hora): se completa con la huella actual sin tocar la hora del ultimo aviso.
  if [ -z "$HUELLA_PREVIA" ]; then printf '%s\n%s\n' "$ULTIMO" "$HUELLA" > "$ESTADO"; fi
fi
CAMBIO=0
if [ -n "$HUELLA_PREVIA" ] && [ "$HUELLA_PREVIA" != "$HUELLA" ]; then CAMBIO=1; fi
if [ "$CAMBIO" = 1 ] || [ $(( AHORA - ULTIMO )) -ge $(( REPETIR_MIN * 60 )) ]; then
  "$AQUI/alertar.sh" "PROBLEMAS DETECTADOS:
$TEXTO" || true
  printf '%s\n%s\n' "$AHORA" "$HUELLA" > "$ESTADO"
fi
exit 1
