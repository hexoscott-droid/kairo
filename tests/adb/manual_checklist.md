# Checklist manual (telemóvel físico)

Estes testes não podem ser automatizados por ADB, porque dependem de ações do utilizador
ou de hardware/serviços reais. Marque cada um com data e resultado.

| # | Teste | Como | Esperado | Resultado |
|---|---|---|---|---|
| M01 | Acesso a notificações | Definições → Acesso a notificações → KAIRO → Ativar. Depois: "lê as minhas notificações do WhatsApp" | Lê as notificações reais, em blocos de 3 | |
| M02 | Sem acesso a notificações | Desative o acesso e repita M01 | Explica o caminho nas definições, sem inventar | |
| M03 | Envio por WhatsApp | "envia mensagem para 853665738 por whatsapp: teste", confirmar | Abre o WhatsApp com a mensagem preparada; o utilizador envia | |
| M04 | Chamada com SIM 1 | "liga para 853665738", escolher SIM 1, confirmar | Chama com o SIM 1 (verificar operadora) | |
| M05 | Chamada com SIM 2 | Idem com SIM 2 | Chama com o SIM 2 | |
| M06 | Chamada sem permissão | Revogue CALL_PHONE e repita M04 | Abre o marcador e diz que não tem permissão | |
| M07 | Voz (botão do microfone) | Toque no microfone, diga "que horas são" | Reconhece e responde por voz | |
| M08 | Interrupção de voz | Peça uma resposta longa e toque no microfone a meio | A fala para de imediato | |
| M09 | Notícias com servidor | Configure `KAIRO_NEWS_BASE_URL` e repita T07–T08 | Notícias com fonte e data; nada antigo como "de hoje" | |
| M10 | Memória após reinício | Guarde um facto, reinicie, consulte | O facto mantém-se | |
| M11 | Atualização por cima | Instale um APK novo (mesma chave) com `adb install -r` | Instala sem desinstalar; dados mantidos | |
| M12 | Ícone | Ecrã inicial | Ícone do olho azul-ciano | |
