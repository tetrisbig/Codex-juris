# Relatório D — Validação real (v1.6, 20 normas)

Todos os comandos abaixo foram executados sobre os assets e o código final
reempacotados em `dist/`. Nenhum resultado é estimado.

## Geração determinística

```
CJ_FETCH_TIMEOUT=8 python3 tools/fetch_redacoes.py
python3 tools/fetch_senado_timeline.py
```

- `history.json`: 18,23 MB; 2.114 artigos; 6.356 versões; 3.704 com texto.
- `timeline.json`: 4,5 MB; 20 normas; 6.353 eventos; 6.353 IDs únicos.
- `docs/GERACAO_RELATORIO.md`: 733 atos consultados; 264 documentos com redação;
  469 sem documento; 40 erros de extração registrados, todos declarados.

## Testes automatizados

```
python3 -m unittest discover -s tools/tests -p 'test_*.py' -v
sh gradlew :app:testDebugUnitTest :app:assembleDebug --offline --rerun-tasks
python3 tools/audit_sqlite.py
```

| Comando | Resultado |
|---|---|
| Testes Python (`test_v16_integrity.py` + `test_v16_database.py`) | **22 testes, 0 falhas** |
| Testes Kotlin (parser, FTS, modelo, esquema v3, diff) | **43 testes, 0 falhas** |
| Gradle `--rerun-tasks` | **BUILD SUCCESSFUL**, 41 tarefas executadas |
| Auditoria SQLite | `integrity_check = ok`, `foreign_key_check = []`, migração v1→v3 preservou texto e nota |

## Regressões jurídicas exigidas

| Caso | Evidência |
|---|---|
| CP art. 110 | `REVOGACAO_PARAGRAFO § 2º` + `REDACAO` preservados; revogação parcial não virou `REVOKED`. |
| CP art. 150 | Apenas `REVOGACAO_PARAGRAFO § 2º`, sem revogação total. |
| CF art. 12 / EC 131/2023 | Cinco operações distintas preservadas, inclusive `REVOGACAO_ALINEA`. |
| CF art. 142 e art. 153 | `text = null`, `EVENT_ONLY`; cláusulas `Revoga-se` e `(Revogado)` rejeitadas como redação. |
| CC art. 3º / Lei 13.146/2015 | Assinatura 2015-07-06, publicação 2015-07-07, `effectiveFrom` 2016-01-03 com fundamento citado. |
| Cláusulas de revogação como redação | **0** ocorrências entre as 668 redações recuperadas, inclusive no APK. |
| Datas de vigência | 6.355 das 6.356 versões seguem sem `effectiveFrom`; nenhuma data foi presumida. |
| Associação por número de artigo | `normMismatch = 0`; 243 associações ambíguas e 564 subdivisões divergentes permaneceram `EVENT_ONLY`. |

## Contrato e artefatos

- Contrato JSON 1.6 validado nos 20 normas: `eventId`, `operation`, `targetKey`,
  `recoveryStatus`, `verification`, `effectsFrom`/`effectsTo`, `previousText`,
  `nextText` e `rationale` presentes conforme o gerador.
- APK inspecionado com `aapt2 dump badging`: `com.codex.juris`,
  `versionCode='8'`, `versionName='1.6'`.
- Dentro do APK: 20 arquivos em `assets/laws/`, `history.json` com 6.356 versões
  e `timeline.json` com 20 normas / 6.353 eventos; 0 cláusulas de revogação como redação.
- `sha256sum -c CHECKSUMS-v1.6.txt`: **3 arquivos OK**.
- URLs HTTP: APK, `src.zip`, `tudo.zip`, índice e checksums retornaram **200**.
- Hashes finais: ver `dist/CHECKSUMS-v1.6.txt` e `dist/INDICE-v1.6.md` (fora
  dos pacotes, para evitar autorreferência).

## Limitações confirmadas, não omitidas

- Planalto ficou inacessível/time-out durante a geração; 469 atos não tiveram
  documento localizado e não receberam redação inferida.
- A recuperação depende de Normas.leg.br/Planalto; Câmara e LexML não forneceram
  redação nesta execução.
- Cobertura documental varia por norma (ver Relatório C); nenhuma lacuna foi
  preenchida com texto compilado vigente disfarçado de redação intermediária.
