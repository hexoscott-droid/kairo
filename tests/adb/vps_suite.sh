#!/usr/bin/env bash
# Testes fisicos da ligacao Android -> VPS (Gemma 3 4B) via ADB.
#
# Requisitos: telemovel ligado (adb devices), KAIRO instalado, servidor configurado
# no ecra "Servidor KAIRO" (endereco + token guardados).
#
#   bash tests/adb/vps_suite.sh                  # casos de conversa com a VPS
#   bash tests/adb/vps_suite.sh --offline        # + teste sem internet (desliga Wi-Fi e dados e repoe)
#
# Opcional: export VPS_TOKEN=<token>  -> verifica que o token NAO aparece no logcat.
# O token nunca e impresso. Gera tests/adb/vps_report.md.
#
# Cada caso espera a resposta no logcat (etiqueta KAIRO-TEST). A VPS pode demorar
# (CPU, Gemma 3 4B): o script espera ate MAX_WAIT segundos por caso.
set -u

PKG=com.kairo.android
ACT="$PKG/.MainActivity"
MAX_WAIT="${MAX_WAIT:-120}"
REPORT="tests/adb/vps_report.md"
RESULTS="$(mktemp)"
OFFLINE=0
LEAK="nao verificado"
[ -n "${VPS_TOKEN:-}" ] && LEAK="ok"

while [ $# -gt 0 ]; do
  case "$1" in
    --offline) OFFLINE=1; shift ;;
    *) echo "argumento desconhecido: $1"; exit 2 ;;
  esac
done

command -v adb >/dev/null || { echo "adb nao encontrado"; exit 2; }
adb get-state >/dev/null 2>&1 || { echo "nenhum dispositivo ligado (adb devices)"; exit 2; }
adb shell pm path "$PKG" 2>/dev/null | grep -q "package:" || { echo "KAIRO nao esta instalado"; exit 2; }

restore_network() {
  adb shell svc wifi enable >/dev/null 2>&1
  adb shell svc data enable >/dev/null 2>&1
}

# run_case ID TEXTO TIPO_REGEX TEXTO_REGEX DESCRICAO
run_case() {
  local id="$1" text="$2" expect="$3" expect_text="$4" desc="$5"
  local b64 dump line kind said status waited=0 seconds
  b64=$(printf '%s' "$text" | base64 | tr -d '\n')
  adb logcat -c
  adb shell am start -n "$ACT" --es kairo_debug_b64 "$b64" --es kairo_debug_id "$id" >/dev/null
  line=""
  while [ "$waited" -lt "$MAX_WAIT" ]; do
    dump=$(adb logcat -d -s KAIRO-TEST:I)
    line=$(printf '%s\n' "$dump" | grep "id=$id " | tail -1)
    [ -n "$line" ] && break
    sleep 2
    waited=$((waited + 2))
  done
  if [ -n "${VPS_TOKEN:-}" ] && printf '%s' "$dump" | grep -qF "$VPS_TOKEN"; then
    LEAK="FALHOU (token apareceu no logcat)"
  fi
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
  seconds="$waited"
  # Campos separados por TAB (o texto pode conter |); pipes escapados no relatorio.
  printf '%s\t%s\t%s\t%s\t%s\t%s\t%s\t%s\n' "$id" "$desc" "$text" "$expect" "$kind" "$seconds" "$status" "$said" >> "$RESULTS"
  printf '%-4s %-8s %-36s tipo=%-18s t=%-4ss texto=%s\n' "$id" "$status" "$text" "$kind" "$seconds" "$said"
}

echo "== KAIRO - ligacao com a VPS ($(date '+%F %T'))"
echo "Verifique antes: ecra 'Servidor KAIRO' com 'Verificar ligacao' com OK."
echo

# Local: nao depende da VPS
run_case V01 "que horas sao" "SPEAK" "^Sao [0-9]{1,2}:[0-9]{2}" "hora (local)"

# VPS: pergunta geral -> Gemma, com aviso de que nao e pesquisa na internet
run_case V02 "pesquisa sobre energia solar" "SPEAK" "sem pesquisa na internet" "pesquisa geral (VPS)"

# VPS: pedido nao reconhecido localmente -> Gemma
run_case V03 "explica-me o que e um algoritmo" "SPEAK" "algoritmo" "explicacao (VPS)"

# VPS: contexto. Indicativo: depende de como o cerebro classifica a frase.
run_case V04 "eu chamo-me Shelton e gosto de tecnologia" "SPEAK|ASK_CLARIFICATION" "" "contexto: apresentacao (indicativo)"
run_case V05 "como me chamo eu" "SPEAK" "Shelton" "contexto: recordar nome (indicativo)"

# VPS: entrada sem sentido -> resposta do modelo ou recusa local se nao houver servidor
run_case V06 "xpto qwerty zz" "SPEAK|REFUSE|ASK_CLARIFICATION" "" "entrada incompreensivel"

if [ "$OFFLINE" -eq 1 ]; then
  echo
  echo "A desligar Wi-Fi e dados para o teste sem internet (serao repostos no fim)..."
  trap restore_network EXIT
  adb shell svc wifi disable >/dev/null 2>&1
  adb shell svc data disable >/dev/null 2>&1
  sleep 3
  run_case V07 "que horas sao" "SPEAK" "^Sao [0-9]{1,2}:[0-9]{2}" "hora sem internet (local)"
  run_case V08 "explica-me o que e um algoritmo" "SPEAK" "Nao consegui ligar" "explicacao sem internet (erro honesto)"
  restore_network
  trap - EXIT
  echo "Rede reposta."
fi

{
  echo "# Relatorio de testes da ligacao com a VPS"
  echo
  echo "Data: $(date '+%F %T') · Dispositivo: $(adb shell getprop ro.product.model 2>/dev/null | tr -d '\r')"
  echo "Token fora do logcat: $LEAK"
  echo
  echo "| Caso | Descricao | Texto | Tipo esperado | Tipo obtido | Tempo (s) | Resultado | Resposta do KAIRO |"
  echo "|---|---|---|---|---|---|---|---|"
  awk -F'\t' '{for(i=1;i<=8;i++){gsub(/\|/,"\\|",$i)}; printf "| %s | %s | %s | %s | %s | %s | %s | %s |\n", $1,$2,$3,$4,$5,$6,$7,$8}' "$RESULTS"
  echo
  total=$(wc -l < "$RESULTS")
  ok=$(awk -F'\t' '$7=="OK"{n++} END{print n+0}' "$RESULTS")
  echo "**Total: $ok/$total OK.** Casos de contexto (V04–V05) são indicativos. Não testa token errado nem notícias."
} > "$REPORT"

echo
echo "Relatorio: $REPORT"
rm -f "$RESULTS"
