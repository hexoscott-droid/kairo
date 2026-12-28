#!/usr/bin/env bash
# Suite de testes fisicos do KAIRO via ADB.
#
# Requisitos: telemovel Android com "Depuracao USB" ativa, adb no PC, APK debug instalado
# (ou use --install com o caminho do APK). Corra a partir da raiz do repositorio:
#
#   bash tests/adb/adb_suite.sh --install app/build/outputs/apk/debug/app-debug.apk
#   bash tests/adb/adb_suite.sh                 # sem instalar
#   bash tests/adb/adb_suite.sh --reboot        # inclui teste de memoria apos reinicio
#
# Cada caso envia um texto ao cerebro como se fosse voz (MainActivity, modo DEBUG)
# e le o resultado no logcat (etiqueta KAIRO-TEST). Gera tests/adb/report.md.
set -u

PKG=com.kairo.android
ACT="$PKG/.MainActivity"
WAIT="${WAIT:-7}"
REPORT="tests/adb/report.md"
RESULTS="$(mktemp)"
INSTALL=""
REBOOT=0

while [ $# -gt 0 ]; do
  case "$1" in
    --install) INSTALL="$2"; shift 2 ;;
    --reboot)  REBOOT=1; shift ;;
    *) echo "argumento desconhecido: $1"; exit 2 ;;
  esac
done

command -v adb >/dev/null || { echo "adb nao encontrado"; exit 2; }
adb get-state >/dev/null 2>&1 || { echo "nenhum dispositivo ligado (adb devices)"; exit 2; }

if [ -n "$INSTALL" ]; then
  adb install -r "$INSTALL" || { echo "falha ao instalar"; exit 2; }
fi

# Permissoes que o KAIRO precisa (concedidas pelo ADB para o teste; o utilizador pode revogar)
for p in RECORD_AUDIO CALL_PHONE READ_PHONE_STATE; do
  adb shell pm grant "$PKG" "android.permission.$p" 2>/dev/null
done

# Estado do acesso a notificacoes (nao e concedido por ADB de forma oficial)
NOTIF_OK=$(adb shell settings get secure enabled_notification_listeners 2>/dev/null | grep -c "$PKG")

# caso | texto | tipo esperado (regex sobre kind) | descricao | texto esperado (regex, opcional)
# Um caso so passa se o TIPO e o TEXTO estiverem corretos.
run_case() {
  local id="$1" text="$2" expect="$3" desc="$4" expect_text="${5:-}"
  local b64 line kind said status
  b64=$(printf '%s' "$text" | base64 | tr -d '\n')
  adb logcat -c
  adb shell am start -n "$ACT" --es kairo_debug_b64 "$b64" --es kairo_debug_id "$id" >/dev/null
  sleep "$WAIT"
  line=$(adb logcat -d -s KAIRO-TEST:I | grep "id=$id " | tail -1)
  if [ -z "$line" ]; then
    kind="(sem resposta)"; said=""; status="FALHOU"
  else
    kind=$(printf '%s' "$line" | sed -n 's/.*kind=\([A-Z_]*\).*/\1/p')
    said=$(printf '%s' "$line" | sed -n 's/.*text=\(.*\)$/\1/p')
    status="OK"
    printf '%s' "$kind" | grep -Eq "^($expect)\$" || status="FALHOU"
    if [ -n "$expect_text" ]; then
      printf '%s' "$said" | grep -Eiq "$expect_text" || status="FALHOU"
    fi
  fi
  printf '%s\t%s\t%s\t%s\t%s\t%s\t%s\n' "$id" "$desc" "$text" "$expect" "$kind" "$status" "$said" >> "$RESULTS"
  printf '%-4s %-8s %-38s tipo=%-22s texto=%s\n' "$id" "$status" "$text" "$kind" "$said"
}

echo "== KAIRO — testes ADB ($(date '+%F %T'))"
echo "Notificacoes ativas para o KAIRO: $([ "$NOTIF_OK" -gt 0 ] && echo sim || echo NAO)"
echo

# --- Informacao local
run_case T01 "que horas sao" "SPEAK" "hora" "^Sao [0-9]{1,2}:[0-9]{2}"
run_case T02 "que dia e hoje" "SPEAK" "data"
run_case T03 "quanta bateria tenho" "SPEAK" "bateria" "bateria"

# --- Aplicacoes
run_case T04 "abre o whatsapp" "SPEAK" "abrir WhatsApp" "abrir"
run_case T05 "abre as definicoes" "SPEAK" "abrir definicoes"
run_case T06 "fecha o youtube" "REFUSE" "fechar app (recusa honesta)" "fechar"

# --- Noticias (sem servidor configurado = erro explicito, nunca noticia inventada)
run_case T07 "quais sao as noticias de hoje" "ASK_CLARIFICATION" "noticias: pede assunto"
run_case T08 "inteligencia artificial" "SPEAK" "noticias: assunto -> pesquisa (sem servidor)" "configurada|ligar"

# --- Notificacoes
run_case T09 "le as minhas notificacoes do whatsapp" "SPEAK" "notificacoes (sem acesso = instrucoes)" "acesso as notificacoes|Nao tenho notificacoes"

# --- Mensagens: preparar, confirmar, cancelar
run_case T10 "envia mensagem para 853665738 por sms: teste adb" "ASK_CONFIRMATION" "mensagem: pede confirmacao" "SMS"
run_case T11 "nao" "SPEAK" "mensagem: cancelar nao envia" "Cancelado"
run_case T12 "envia mensagem para 853665738 por sms: teste adb" "ASK_CONFIRMATION" "mensagem: nova tentativa"
# O cerebro devolve SPEAK_AND_ACT; o MainActivity executa a acao e devolve SPEAK (ou ERROR).
run_case T13 "sim" "SPEAK" "mensagem: confirmar prepara a app de SMS" "^Preparei a mensagem"

# --- Chamadas (com 1 SIM: confirmacao; com 2 SIM: pergunta qual)
run_case T14 "liga para 853665738" "ASK_CONFIRMATION|ASK_CLARIFICATION" "chamada: pede SIM/confirmacao" "SIM|Confirma"
run_case T15 "nao" "SPEAK" "chamada: cancelar" "Cancelado|Nao ha nada"

# --- Memoria
run_case T16 "lembra-te que a reuniao e amanha" "SPEAK" "memoria: guardar" "Anotado"
run_case T17 "o que te disse sobre reuniao" "SPEAK" "memoria: consultar" "reuniao"

# --- Robustez
run_case T18 "compra um carro" "REFUSE" "fora de ambito (recusa)" "alcance"
# Com servidor configurado, entradas nao reconhecidas vao a VPS (SPEAK); sem servidor, sao recusadas.
run_case T19 "xpto qwerty zz" "ASK_CLARIFICATION|REFUSE|SPEAK" "entrada incompreensivel"

if [ "$REBOOT" -eq 1 ]; then
  echo; echo "A reiniciar o telemovel..."
  adb reboot
  adb wait-for-device
  sleep 25
  for p in RECORD_AUDIO CALL_PHONE READ_PHONE_STATE; do adb shell pm grant "$PKG" "android.permission.$p" 2>/dev/null; done
  run_case T20 "o que te disse sobre reuniao" "SPEAK" "memoria apos reinicio do telemovel"
fi

# --- Relatorio
{
  echo "# Relatorio de testes ADB"
  echo
  echo "Data: $(date '+%F %T') · Dispositivo: $(adb shell getprop ro.product.model 2>/dev/null | tr -d '\r') · Android: $(adb shell getprop ro.build.version.release 2>/dev/null | tr -d '\r')"
  echo "Acesso a notificacoes ativo: $([ "$NOTIF_OK" -gt 0 ] && echo sim || echo nao)"
  echo
  echo "| Caso | Descricao | Texto | Tipo esperado | Tipo obtido | Resultado | Resposta do KAIRO |"
  echo "|---|---|---|---|---|---|---|"
  awk -F'\t' '{for(i=1;i<=7;i++){gsub(/\|/,"\\|",$i)}; printf "| %s | %s | %s | %s | %s | %s | %s |\n", $1,$2,$3,$4,$5,$6,$7}' "$RESULTS"
  echo
  total=$(wc -l < "$RESULTS"); ok=$(awk -F'\t' '$6=="OK"{n++} END{print n+0}' "$RESULTS")
  echo "**Total: $ok/$total OK.** Casos que dependem de acessos do utilizador (notificacoes, SIM, servidor) devem ser verificados manualmente (ver manual_checklist.md)."
} > "$REPORT"

echo
echo "Relatorio: $REPORT"
rm -f "$RESULTS"
