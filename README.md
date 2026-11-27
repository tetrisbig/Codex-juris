# Codex Juris

Vade mecum offline para Android, construído sobre a base pública
[LawCodex/br](https://github.com/LawCodex/br) (Markdown com frontmatter YAML,
textos compilados do Portal da Legislação do Planalto).

## Versão atual

**1.7 (em validação local, sem release pública).** Mantém o acervo offline e acrescenta
rastreamento documental, vigência fundamentada (`effectiveBasis`/`rationale`) e um
coordenador de atualização de dados sem reinstalação. A versão da base é exibida em
Perfil; o canal de atualização é configurável e, vazio, o app permanece 100% offline.
Nenhuma lacuna jurídica foi preenchida por inferência: textos não localizados seguem
como `EVENT_ONLY` e vigências sem base como `UNKNOWN`.

## O que está incluído

20 normas reais, empacotadas como assets e indexadas no primeiro uso:

| Norma | Artigos |
|---|---|
| Constituição da República de 1988 | 285 |
| Código Civil (Lei 10.406/2002) | 2.082 |
| Código de Processo Civil (Lei 13.105/2015) | 1.074 |
| Código Penal (Decreto-Lei 2.848/1940) | 426 |
| Código de Processo Penal (Decreto-Lei 3.689/1941) | 846 |
| Código de Trânsito Brasileiro (Lei 9.503/1997) | 390 |
| Código Tributário Nacional (Lei 5.172/1966) | 231 |
| CLT (Decreto-Lei 5.452/1943) | 1.007 |
| Estatuto da Criança e do Adolescente (Lei 8.069/1990) | 329 |
| Código de Defesa do Consumidor (Lei 8.078/1990) | 130 |
| LINDB (Decreto-Lei 4.657/1942) | 30 |
| Lei de Execução Penal (Lei 7.210/1984) | 219 |
| Lei de Improbidade Administrativa (Lei 8.429/1992) | 35 |
| Lei dos Juizados Especiais (Lei 9.099/1995) | 99 |
| Estatuto da Pessoa Idosa (Lei 10.741/2003) | 118 |
| Lei Maria da Penha (Lei 11.340/2006) | 46 |
| Lei de Drogas (Lei 11.343/2006) | 100 |
| Lei de Acesso à Informação (Lei 12.527/2011) | 49 |
| LGPD (Lei 13.709/2018) | 79 |
| Lei de Licitações (Lei 14.133/2021) | 196 |

Total: **7.771 artigos**. Nenhum texto, súmula, jurisprudência ou data de
vigência foi inventado — tudo vem dos arquivos originais.

## Telas

- **Leis** — hub com filtros, destaque da CF/88, grade de normas e “Continuar leitura”.
- **Leitor** — artigos por norma, cabeçalhos de divisão (Título/Capítulo), serif/sans,
  tamanho de fonte persistido, TTS em pt-BR, salto para artigo e progresso de leitura.
- **Pesquisa** — FTS4 com prefixo, frases entre aspas, operadores E/OU/NÃO e busca por número.
- **Artigo** — texto integral, cópia de citação ABNT, favorito, TTS, anotações com cor e remissões.
- **Comparar** — diff palavra a palavra (Myers em espaço linear) **sempre no
  sentido cronológico correto**: anterior → selecionada. A linha do tempo usa os
  **Dados Abertos do Senado** com dispositivo exato (`Art. 110, § 2`), operação
  classificada, ID estável e datas distintas de assinatura/publicação; filtros
  por ano, norma alteradora e tipo de operação. Cada versão mostra seu
  `recoveryStatus` e as avaliações de verificação; texto não recuperado aparece
  como "redação não registrada", com link da fonte oficial. O histórico liga
  cada versão ao evento que a produziu (`eventId`).
- **Compartilhar** — card 1080×1920 (story) ou 1080×1080 (feed) desenhado em
  `android.graphics`, com tema, URN LexML e aviso do DOU; compartilhamento via FileProvider.
- **Anotações** e **Perfil** — notas locais e diagnóstico da base (contagens, snapshot, reingestão).

## Arquitetura

- Kotlin + Jetpack Compose + Material 3, tema escuro próprio (`ui/theme/Theme.kt`).
- Persistência: `SQLiteOpenHelper` puro (`data/LawDatabase.kt`) com FTS4 `unicode61`.
- Parser próprio (`data/LawParser.kt`) para os dois formatos do repositório:
  `**Art. 1.228.** ...` e `###### Art. 5º`, incluindo o negrito que “vaza”
  (`**Art. 928. O** incapaz...`) e sufixos de letra (`Art. 8º-A`).
- Sem rede em runtime; sem Room; sem dependências de ícones estendidos.
- Linha do tempo oficial: `tools/fetch_senado_timeline.py` consulta a API
  `legis.senado.leg.br/dadosabertos` em tempo de build e grava
  `assets/senado/timeline.json` (20 normas, **6.353 eventos**, ~4,5 MB). Cada evento
  preserva o dispositivo exato do Senado (`Art. 110, § 2`, `Art. 12, § 4, Inciso 2,
  Alínea a`), operação classificada, ID estável e datas distintas de assinatura e
  publicação. O app apenas lê o asset (`data/SenadoTimeline.kt`), com cache em memória.
- Histórico de redações: `tools/fetch_redacoes.py` → `assets/lawversions/history.json`
  (**2.114 artigos, 6.356 versões, 3.704 com texto**). Cada versão traz
  `recoveryStatus`, avaliações separadas de fonte/texto/associação/datas, `eventId`
  ligado à timeline e `evidenceUrl`. Redações intermediárias são transcritas por
  atos alteradores oficiais (Normas.leg.br e Planalto) somente quando a norma de
  destino **e** a subdivisão conferem; caso contrário a versão fica `EVENT_ONLY`.
- Persistência 1.6: banco v3 com `article_history` estendida e tabelas normalizadas
  `source_document`, `legal_event`, `event_target`, `publication`, `validity_period`
  e `verification_log`. A migração usa `PRAGMA table_info` antes de cada `ALTER TABLE`
  e não apaga notas, favoritos, capturas locais nem progresso de leitura.

## Build

```sh
cd ~/projects/CodexJuris
sh gradlew :app:assembleDebug
```

APK: `app/build/outputs/apk/debug/app-debug.apk`

Para atualizar a linha do tempo oficial (requer rede, roda só no build):

```sh
python3 tools/fetch_senado_timeline.py
```

```sh
python3 tools/fetch_redacoes.py
```

Testes de dados e de consulta:

```sh
sh gradlew :app:testDebugUnitTest
python3 -m unittest discover -s tools/tests -p 'test_*.py' -v
```

Os testes Python verificam o contrato 1.6 dos JSON (IDs únicos, operações,
statuses, verificação), as regressões CP 110/150 e CF 12, a separação
assinatura/publicação/vigência e a ausência de texto inventado em `EVENT_ONLY`.
Os testes Kotlin cobrem parser, FTS, modelo, esquema v3 e o motor de diff
(43 testes). Entre outras coisas, verificam que cada arquivo tem artigos com texto,
que a contagem de artigos bate com o número de inícios de artigo do Markdown,
que o texto vazado no negrito entra no artigo correto e que a consulta FTS é
montada sem operadores órfãos.

## Limitações honestas

- **20 normas**, com parser, dispositivos e histórico validados. A Lei Maria da
  Penha é a única exceção de origem: o arquivo do LawCodex/br trazia HTML UTF-16
  corrompido, então o texto vigente veio da compilação oficial da Normas.leg.br
  (URN declarada no frontmatter); nenhuma redação foi reconstruída por inferência.
- O histórico oficial traz a redação original do Planalto e a vigente do
  compilado; redações intermediárias só entram quando o ato alterador oficial
  cita o texto **e** a subdivisão confere. As demais (2.652 versões) exibem
  "redação não registrada" — nada é fabricado.
- Assinatura, publicação e vigência são campos separados. `effectiveFrom` só foi
  preenchido com evidência citada (caso do CC art. 3º); as demais versões não
  receberam data de vigência presumida.
- Revogação parcial não é tratada como total: CP art. 110 e art. 150 tiveram
  apenas o § 2º revogado; EC 131/2023 gerou cinco operações distintas no art. 12
  da CF, preservadas sem dedup.
- O repositório não traz súmulas nem jurisprudência; o app não as inventa.
- A linha do tempo reflete o que o Senado registrava na data de geração do asset.
  Atos sobre dispositivos revogados podem constar mesmo sem o artigo na base
  compilada; nesses casos o app simplesmente não os exibe.
- Texto compilado não substitui o publicado no DOU. O APK é assinado em modo
  debug (distribuição por LAN).

## Documentação

- [Arquitetura do projeto e dos dados](docs/ARQUITETURA_E_DADOS.md)
- [Histórico de redações e princípios documentais](docs/HISTORICO_LEGISLATIVO.md)
- [Relatório de geração e limitações medidas](docs/GERACAO_RELATORIO.md)
- [Changelog](docs/CHANGELOG.md)

## v1.7 — Fase A (fundação, sem promoção de dados)

- `tools/cjhttp.py`: único cliente HTTP, com `sha256(URL)`, retry/backoff/jitter,
  checkpoint, circuit breaker e log JSONL por execução.
- `tools/connectors.py`: contrato único de conector; falha é traduzida em
  `Documento.vazio`, nunca em exceção para o gerador.
- [Linha de base medida](docs/BASELINE_V17.md): 469 atos sem documento
  (20 de 2020 em diante), 261 revogações sem texto no JSON final e 564
  subdivisões sem correspondência.
- [Métricas por fonte](docs/GERACAO_RELATORIO.md#métricas-de-geração--fase-a-v17):
  dry-run determinístico com fixtures reais; nenhuma requisição de rede.
- Fixtures congeladas em `tools/tests/fixtures/` (origem e pendências em
  `tools/tests/fixtures/README.md`).
- A Fase A **não altera** os assets da v1.6: os contadores continuam iguais.
