# contract.py - Documentacao

**Ficheiro:** prototype/brain/contract.py
**Versao:** 1.0
**Estado:** criado

## O que foi feito

- Criado o contrato de saida do cerebro (7 tipos de output).
- Definido o tipo `Intention` (comando estruturado para o controlador Android).
- Adicionado helper `output_kind()` para introspecao do tipo de output.
- Usados `dataclass(frozen=True)` para tornar os tipos imutaveis.

## Decisoes aplicadas

- Q1: offline-first (nada de rede neste ficheiro).
- Q3: personalidade fixa - o contrato nao impoe tom, so tipos.
- Q5: limiar de confianca vive no classificador, nao aqui.

## Tipos de output (os 7)

| Tipo | Uso | Campos |
|------|-----|--------|
| `Speak` | So fala | `text` |
| `SpeakAndAct` | Fala + executa | `text`, `intention` |
| `Act` | So executa | `intention` |
| `AskClarification` | Pergunta | `question` |
| `NeedsPermission` | Pede permissao | `permission`, `intention` |
| `Refuse` | Recusa | `reason` |
| `Error` | Erro tecnico | `reason` |

## Tipo auxiliar

- `Intention` - comando estruturado
  (type, action, params, confidence, spoken_ack)
- `BrainOutput` - union dos 7 tipos

## Alteracoes

- v1.0 (inicial): criacao do ficheiro.

## Notas

- O cerebro NUNCA executa nada - so devolve um `BrainOutput`.
- O controlador Android interpreta `Intention`, nao o cerebro.
- Os tipos sao `frozen=True` para evitar mutacao acidental.
- Port para Kotlin: mapear cada dataclass para `sealed class`/`data class`.
