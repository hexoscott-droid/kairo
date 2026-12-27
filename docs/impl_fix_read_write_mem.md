# Fix: READ de memoria classificado como WRITE

**Ficheiro:** app/src/main/python/kairo_brain/classifier.py
**Versao:** 1.3

## Sintoma

O ficheiro kairo_memory.json continha o facto errado:

    "do que te disse sobre aniversario"

Isto veio de uma tentativa de leitura ("lembras-te do que te disse
sobre aniversario") interpretada como escrita.

## Causa

1. _WRITE_MEM_RE era verificado ANTES dos _READ_MEM_RES.
2. _WRITE_MEM_RE aceitava "lembra-te" + qualquer coisa (o "(que )?"
   era opcional), por isso "lembra-te do que te disse..." casava
   como escrita com fact = "do que te disse sobre aniversario".
3. _READ_MEM_RES[0] exigia "lembras[- ]te" com "s" obrigatorio,
   entao nao apanhava o input se o STT tivesse perdido o "s".

## Solucao

1. READ verificado ANTES de WRITE.
2. _READ_MEM_RES[0] usa "lembras?" (aceita com e sem "s"),
   porque "que te disse" e inequivocamente interrogativo.
3. _INTERROGATIVE_START guard no WRITE: rejeita fact que comeca
   por "do que", "o que", "a que", "os que", "as que".

## Casos validados (9 testes)

| Input | Esperado |
|-------|----------|
| lembras-te do que te disse sobre aniversario | LEITURA, kw=aniversario |
| lembra-te do que te disse sobre aniversario | LEITURA, kw=aniversario |
| lembras-te do que te disse | LEITURA, kw=None |
| o que te disse sobre cafe | LEITURA, kw=cafe |
| lembras-te de aniversario | LEITURA, kw=aniversario |
| lembra-te que gosto de cafe | ESCRITA, fact=gosto de cafe |
| guarda que o aniversario e amanha | ESCRITA, fact=o aniversario e amanha |
| memoriza que tenho consulta as 5 | ESCRITA, fact=tenho consulta as 5 |
| lembra-te de aniversario | ESCRITA, fact=de aniversario |

## Nota

O facto errado continua no ficheiro kairo_memory.json do telefone.
Limpar com:

    adb shell run-as com.kairo.android rm files/kairo_memory.json

## Alteracoes

- v1.3: READ antes de WRITE + padrao lembras? + guard interrogativo.
