#!/usr/bin/env bash
# Auditoria SOMENTE DE LEITURA da VPS do KAIRO. Não altera nada.
# Uso na VPS:   bash auditoria_vps.sh > auditoria.txt 2>&1
# Não imprime valores de segredos: variáveis com TOKEN/KEY/SECRET/PASS são mascaradas.
set -u
APP=/opt/kairo-api

sec() { echo; echo "===== $1"; }
mask() { sed -E 's/((TOKEN|KEY|SECRET|PASS|PASSWORD|AUTH)[A-Z_]*)=.*/\1=***MASCARADO***/I'; }

sec "Sistema"
uname -a; cat /etc/debian_version 2>/dev/null; uptime
df -h / | tail -1; free -m | head -2

sec "Processos e portas em escuta"
ss -ltnp 2>/dev/null | head -40

sec "Servicos systemd relacionados"
systemctl list-units --type=service --no-pager 2>/dev/null | grep -Ei 'kairo|ollama|node|nginx|caddy|api' || echo "(nenhum encontrado)"

sec "Versoes"
node -v 2>/dev/null; npm -v 2>/dev/null; python3 -V 2>/dev/null; ollama -v 2>/dev/null

sec "Ollama: modelos instalados e carregados"
ollama list 2>/dev/null || echo "(ollama indisponivel)"
ollama ps 2>/dev/null || true

sec "Estrutura de $APP (sem node_modules, sem .git)"
if [ -d "$APP" ]; then
  find "$APP" -path '*/node_modules' -prune -o -path '*/.git' -prune -o -maxdepth 3 -print 2>/dev/null | sed "s|$APP|.|" | sort | head -200
else
  echo "$APP nao existe"
fi

sec "package.json"
[ -f "$APP/package.json" ] && cat "$APP/package.json" || echo "(sem package.json)"

sec "Variaveis de ambiente do servico (mascaradas)"
for f in "$APP/.env" "$APP/.env.example"; do
  [ -f "$f" ] && { echo "--- $f"; mask < "$f"; }
done
systemctl show kairo-api 2>/dev/null | grep -E '^(ExecStart|WorkingDirectory|User|Environment)=' | mask || true

sec "Endpoints locais (saude)"
curl -s -m 5 -o /dev/null -w "/health -> %{http_code}\n" http://127.0.0.1:3080/health
curl -s -m 5 http://127.0.0.1:3080/health | head -c 500; echo

sec "Ollama acessivel apenas localmente? (deve ser 127.0.0.1)"
ss -ltn 2>/dev/null | grep -E '11434|3080' || echo "(portas 11434/3080 nao encontradas)"

sec "Firewall"
(ufw status verbose 2>/dev/null || nft list ruleset 2>/dev/null | head -60 || iptables -S 2>/dev/null | head -60) || echo "(sem firewall visivel)"

sec "Logs recentes do servico (ultimas 40 linhas, mascaradas)"
journalctl -u kairo-api -n 40 --no-pager 2>/dev/null | mask || echo "(sem journal)"

sec "Concluido"
echo "Envie este ficheiro completo para revisão. Revise antes: não contém segredos conhecidos."
