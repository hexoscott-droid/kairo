# Auditoria da VPS — resultado (2026-12-28)

Fonte: output de `docs/vps/auditoria_vps.sh` executado pelo utilizador em `/opt/kairo-api`.
Segredos mascarados no original; nenhum valor sensível foi registado aqui.

## Estado

| Componente | Estado | Observação |
|---|---|---|
| kairo-api (Node 22, Express 5) | ativo | `/health` → 200, modelo `gemma3:4b` |
| Ollama 0.40.26 | ativo | modelos: `gemma3:4b`, `qwen3:4b`; **escuta só em 127.0.0.1:11434** (correto) |
| Caddy | ativo | portas 80 e 443; admin em 127.0.0.1:2019 |
| cloudflared (kairo-tunnel) | ativo | expõe o serviço ao exterior |
| VNC (Xvnc) | ativo | só em 127.0.0.1:5901 |
| SSH | ativo | 22 |
| Disco / RAM | 63% / 806 MB usados de 8 GB | folga suficiente |

## Problemas

| # | Gravidade | Problema | Evidência | Correção proposta |
|---|---|---|---|---|
| 1 | **Alta** | API escuta em `0.0.0.0:3080` | `ss -ltnp`: `node … 0.0.0.0:3080` | Bind em `127.0.0.1`; expor só pelo Caddy/túnel |
| 2 | Alta | Firewall de entrada não verificado | secção `input` não apareceu no output | Verificar `nft list ruleset` ou `ufw status`; bloquear 3080 exterior |
| 3 | Média | `trust proxy` desligado com `X-Forwarded-For` presente | erro `ERR_ERL_UNEXPECTED_X_FORWARDED_FOR` nos logs | `app.set('trust proxy', <nº de proxies>)` depois de confirmar a cadeia (Cloudflare → Caddy → Node) |
| 4 | Baixa | Import por defeito obsoleto do `express-rate-limit` | `WRN_ERL_DEPRECATED_DEFAULT_EXPORT` | `import { rateLimit } from 'express-rate-limit'` |
| 5 | Baixa | Serviço reiniciado duas vezes em 2026-12-28 (06:33 e 06:35) | `journalctl` | Confirmar se foi manual (deploy) |
| 6 | Informativa | Ficheiros `auditoria.txt` e `auditoria_vps.sh` criados em `/opt/kairo-api` | listagem | Remover depois de analisados |

## Em falta para auditar o servidor completo

- `index.js` (rotas, autenticação, `/api/chat`, streaming, limites). **Enviar com os segredos removidos.**
- Configuração do Caddy (`/etc/caddy/Caddyfile`) e do túnel (`systemctl cat kairo-tunnel`), sem tokens.
- Regras de entrada do firewall (`nft list ruleset | grep -A10 'hook input'` ou `ufw status verbose`).

## Decisão

Nenhuma alteração foi feita no servidor. As correções 1 a 4 dependem de ver `index.js` e a configuração
do proxy, para não quebrar o acesso do telemóvel.
