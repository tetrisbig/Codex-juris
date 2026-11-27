# Relatório E — Entrega (v1.6)

## O que mudou em relação ao artefato 1.5

- Histórico legislativo passou a ser documental: cada versão liga dispositivo,
  ato alterador, publicação, assinatura, vigência (quando comprovada) e fonte.
- Eventos granulares preservam operações simultâneas no mesmo artigo/data;
  revogação total, parcial, §, inciso, alínea e item são distinguíveis.
- Banco v3 normalizado (`legal_event`, `event_target`, `publication`,
  `validity_period`, `verification_log`, `source_document`) com migração v1/v2
  sem `DROP` e sem perda de notas, favoritos ou progresso.
- `Diff.kt` compara anterior → posterior com tokenizer que preserva espaços,
  pontuação, quebras e numeração; `CompareScreen` mostra contexto documental e
  filtros por período, norma e operação.
- Cobertura ampliada de 8 para 20 normas, com parser e dispositivos validados.

## Números entregues

| Item | Valor |
|---|---:|
| Normas com texto e histórico | 20 |
| Artigos nos assets | 7.771 |
| Artigos com histórico | 2.114 |
| Eventos oficiais | 6.353 |
| Versões com histórico | 6.356 |
| Versões com texto confirmado | 3.704 |
| Versões `EVENT_ONLY` | 2.652 |
| Atos alteradores consultados | 733 |
| Redações recuperadas | 668 |
| Associações ambíguas | 243 |
| Subdivisões sem correspondência | 564 |
| Revogações sem texto | 193 |
| Datas de vigência confirmadas | 1 |
| Testes Python | 22 (0 falhas) |
| Testes Kotlin | 43 (0 falhas) |

## Artefatos

| Artefato | Tamanho |
|---|---:|
| `dist/CodexJuris-1.6.apk` | 16 MB |
| `dist/CodexJuris-1.6-src.zip` | 3,3 MB |
| `dist/CodexJuris-1.6-tudo.zip` | 22 MB |

SHA-256 final em `dist/CHECKSUMS-v1.6.txt` e `dist/INDICE-v1.6.md` (fora dos
pacotes, para evitar autorreferência).

- `versionCode = 8`, `versionName = 1.6`.
- Links LAN e índice em `dist/INDICE-v1.6.md`.
- Checksums em `dist/CHECKSUMS-v1.6.txt`, verificados com `sha256sum -c`.
- Todos os cinco URLs retornaram HTTP 200 após a republicação.

## Relatórios

- `docs/RELATORIO_A_CORRECOES.md` — problemas, causas, soluções e testes.
- `docs/RELATORIO_B_BANCO.md` — auditoria SQLite real e migração.
- `docs/RELATORIO_C_COBERTURA.md` — cobertura por norma, sem estimativa.
- `docs/RELATORIO_D_VALIDACAO.md` — comandos, regressões e hashes.
- `docs/GERACAO_RELATORIO.md` — métricas do gerador.
- `docs/ARQUITETURA_E_DADOS.md` — arquitetura completa, contratos, esquema
  SQLite e conjunto de dados.
- `docs/HISTORICO_LEGISLATIVO.md` — contrato, princípios e limitações.
- `docs/CHANGELOG.md` — evolução 1.0 → 1.6.

## Estado final

A entrega está completa e pronta para instalação. Nenhuma redação, data ou
cobertura foi inventada. Lacunas documentais são exibidas explicitamente como
`EVENT_ONLY` / "redação não registrada", inclusive quando a fonte oficial não
foi localizada. Nenhum push ou merge foi realizado; `CodexJuris` não é
repositório git, portanto as alterações permanecem no diretório de trabalho.
