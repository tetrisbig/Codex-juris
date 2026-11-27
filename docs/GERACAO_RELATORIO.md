# Relatório de geração — CodexJuris 1.6

- Gerador: 1.6 (determinístico; snapshots em `tools/atos_cache`).
- Normas: 20; artigos com histórico: 2114.
- Eventos oficiais encontrados: 6353.
- Eventos duplicados por CHAVE-incorreta: 0 (IDs distintos por dispositivo/operação).
- Eventos sem publicação localizada: 0.
- Atos alteradores com redação pendente consultados: 733; documentos com redação localizada: 264; não localizados: 469; fontes: {'normas.leg.br': 241, 'Planalto': 23}.
- Redações recuperadas: 668; associações ambíguas: 243; subdivisão sem correspondência: 564; revogações mantidas sem texto: 193.
- Versões sem redação: 2652.
- Datas de vigência não confirmadas: 6355 (assinatura/publicação não as preenchem).
- Tipos: {'ALTERED': 3314, 'CURRENT': 2044, 'ORIGINAL': 922, 'REVOKED': 76}.
- Erros de extração registrados: 40.

## Limitações explícitas

- `effectiveFrom`/`effectiveTo` ficam nulos salvo quando o dispositivo de vigência foi identificado e citado em `rationale`.
- Revogação total exige que o Senado indique o artigo inteiro; parágrafos, incisos e alíneas são alterações com operação específica.
- Texto compilado vigente nunca é apresentado como redação intermediária.
- Quando há ambiguidade na associação do ato alterador, a versão permanece `EVENT_ONLY`.

## Erros (amostra)

- redação não localizada: Medida Provisória nº 905 de 11/11/2019
- redação não localizada: Lei nº 7.209 de 11/07/1984
- redação não localizada: Decreto-Lei nº 229 de 28/02/1967
- redação não localizada: Lei nº 12.010 de 03/08/2009
- redação não localizada: Lei nº 6.514 de 22/12/1977
- redação não localizada: Decreto-Lei nº 8.740 de 19/01/1946
- redação não localizada: Lei nº 13.874 de 20/09/2019
- redação não localizada: Lei nº 12.403 de 04/05/2011
- redação não localizada: Lei nº 11.719 de 20/06/2008
- redação não localizada: Medida Provisória nº 808 de 14/11/2017
- redação não localizada: Medida Provisória nº 869 de 27/12/2018
- redação não localizada: Decreto-Lei nº 6.353 de 20/03/1944
- redação não localizada: Decreto-Lei nº 925 de 10/10/1969
- redação não localizada: Decreto-Lei nº 926 de 10/10/1969
- redação não localizada: Lei nº 14.440 de 02/09/2022
- redação não localizada: Lei nº 10.792 de 01/12/2003
- redação não localizada: Medida Provisória nº 89 de 22/09/1989
- redação não localizada: Decreto-Lei nº 1.535 de 13/04/1977
- redação não localizada: Lei nº 12.594 de 18/01/2012
- redação não localizada: Lei nº 2.244 de 23/06/1954

<!-- INICIO METRICAS V1.7 -->

## Métricas de geração — Fase A (v1.7)

- Dry-run offline com 6 fixtures, `run_id = fixtures-v17-a`.
- Logs: `tools/state/logs/http-fixtures-v17-a.jsonl`.
- Nenhuma requisição real foi feita neste dry-run; o cache usado foi temporário.

| Fonte | Requisições | Cache hits | Falhas | Retentativas | Bytes | Duração (ms) |
|---|---:|---:|---:|---:|---:|---:|
| dou | 2 | 1 | 0 | 0 | 2236 | 1 |
| lexml | 2 | 1 | 0 | 0 | 7936 | 3 |
| planalto | 4 | 2 | 0 | 0 | 185640 | 4 |
| senado-legis | 4 | 2 | 0 | 0 | 1317908 | 9 |

### Tempo por fase

- A1–A5 (coleta com fixtures): **17 ms** medidos no dry-run; tempo de CPU varia por máquina e não é dado jurídico.
- A6 (geração deste relatório): incluído no total acima; nenhuma rede foi tocada.
- Tokens de modelo: **0** — o pipeline é determinístico e não usa inferência para decidir redação, data ou cobertura.

### Falhas por categoria

- Nenhuma falha no dry-run.

### Contadores antes/depois (Fase A não altera dados)

| Métrica | Linha de base v1.6 | Estado atual |
|---|---:|---:|
| Atos sem documento | 469 | 469 |
| Redações recuperadas | 668 | 668 |
| Subdivisões sem correspondência | 564 | 564 |
| Revogações sem texto (JSON final) | 261 | 261 |
| `normMismatch` | 0 | 0 |

A Fase A entrega infraestrutura, não cobertura nova: a igualdade dos contadores é o resultado esperado e impede atribuir ganho que não aconteceu.

<!-- FIM METRICAS V1.7 -->
