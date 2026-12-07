#!/usr/bin/env bash
# Envia una alerta de operacion. Uso: ops/alertar.sh "mensaje"
# Canales (configura UNO o ambos con variables de entorno; sin ninguno solo escribe en pantalla y en syslog):
#   ALERTA_WEBHOOK_URL            URL de un webhook (Slack, Discord, Mattermost...). Se envia {"text":..., "content":...}
#   ALERTA_TELEGRAM_TOKEN + ALERTA_TELEGRAM_CHAT_ID    bot de Telegram (BotFather) y chat donde avisar
#   ALERTA_PREFIJO                texto al inicio del mensaje (por defecto "[CheerManager]")
# Nunca falla el script que lo llama: si el envio no funciona, lo dice por stderr y sale con 0.
# "No funciona" incluye que el servicio RESPONDA con error (401 por un token malo, 400 por un cuerpo invalido): curl
# usa --fail, asi que ya no se da por enviada una alerta que el servicio rechazo.
# El token de Telegram y la URL del webhook (que suele ser un secreto) viajan por stdin (curl -K -), no como argumentos:
# asi no se ven con `ps` mientras curl corre.
set -uo pipefail
MSG="${1:?uso: alertar.sh \"mensaje\"}"
PREFIJO="${ALERTA_PREFIJO:-[CheerManager]}"
TEXTO="$PREFIJO $(hostname 2>/dev/null || echo servidor): $MSG"
echo "ALERTA: $TEXTO" >&2
command -v logger >/dev/null 2>&1 && logger -t cheermanager-ops "$TEXTO" || true

# Escapa para JSON: bytes invalidos en UTF-8 y caracteres de control se descartan (salvo tab, salto de linea y retorno de
# carro, que se escapan), y despues barra, comillas, tab, retorno y saltos de linea.
json_escape() {
  local limpio
  if command -v iconv >/dev/null 2>&1; then limpio="$(printf '%s' "$1" | iconv -f UTF-8 -t UTF-8 -c 2>/dev/null)"; else limpio="$1"; fi
  printf '%s' "$limpio" | tr -d '\000-\010\013\014\016-\037' \
    | sed -e 's/\\/\\\\/g' -e 's/"/\\"/g' -e 's/\t/\\t/g' -e 's/\r/\\r/g' \
    | awk 'BEGIN{ORS="\\n"} {print}' | sed 's/\\n$//'
}
J="$(json_escape "$TEXTO")"

# curl lee la URL desde su configuracion (stdin). Las comillas y saltos de linea de la URL se neutralizan.
url_en_config() { printf 'url = "%s"\n' "$(printf '%s' "$1" | tr -d '\r\n' | sed 's/"/%22/g')"; }

if [ -n "${ALERTA_WEBHOOK_URL:-}" ]; then
  url_en_config "$ALERTA_WEBHOOK_URL" | curl -sS --fail -m 15 -K - -H 'Content-Type: application/json' \
    -d "{\"text\":\"$J\",\"content\":\"$J\"}" >/dev/null || echo "No se pudo enviar la alerta al webhook (error de red o el servicio la rechazo)" >&2
fi
if [ -n "${ALERTA_TELEGRAM_TOKEN:-}" ] && [ -n "${ALERTA_TELEGRAM_CHAT_ID:-}" ]; then
  TG_BASE="${ALERTA_TELEGRAM_API_BASE:-https://api.telegram.org}"
  url_en_config "$TG_BASE/bot${ALERTA_TELEGRAM_TOKEN}/sendMessage" | curl -sS --fail -m 15 -K - \
    --data-urlencode "chat_id=${ALERTA_TELEGRAM_CHAT_ID}" --data-urlencode "text=$TEXTO" >/dev/null \
    || echo "No se pudo enviar la alerta a Telegram (error de red o el servicio la rechazo: revisa el token y el chat)" >&2
fi
exit 0
