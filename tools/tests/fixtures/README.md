# Fixtures congelados — Fases A5/B (v1.7)

Amostras **reais**, capturadas em 27/11/2026. Nenhum teste da suíte acessa a rede;
as amostras são apenas leitura.

| Arquivo | Origem canônica | Observação |
|---|---|---|
| `senado_norma.json` | `https://legis.senado.leg.br/dadosabertos/LEI-10406-2002.json` (snapshot em `tools/senado_cache/LEI-10406-2002.json`) | Detalhe de norma do Dados Abertos do Senado. |
| `senado_processo.json` | `https://legis.senado.leg.br/dadosabertos/processo.json?numdias=1` | Rota sucessora confirmada na OpenAPI 4.1.3.120 para o antigo `/materia/atualizadas`. |
| `planalto_norma.html` | `https://www.planalto.gov.br/ccivil_03/leis/L9099.htm` | Texto compilado vigente; snapshot em `tools/atos_cache/`. |
| `planalto_ato.html` | `https://www.planalto.gov.br/ccivil_03/LEIS/L7414.htm` | Ato alterador com `passa a vigorar`; snapshot em `tools/atos_cache/`. |
| `dou_materia.html` | `https://pesquisa.in.gov.br/imprensa/jsp/visualiza/index.jsp?jornal=601&pagina=1&data=04/11/2026` | Página real do DOU em `frameset`; o texto vem do visualizador/PDF. |
| `lexml_portal.html` | `https://www.lexml.gov.br/` | Confirma presença da documentação, inclusive 'Parte 4 – Coleta de Metadados'. |
| `dou_article_do1.xml` | payload real do INLABS (`DO1`, Portaria SE/MDA nº 5, de 23/06/2026, `id=50000041`), espelhado em `https://github.com/bessavagner/regwatch/blob/main/src/gazette/tests/fixtures/dou/do1_portaria_50000041.xml` | XML de matéria do DOU com `<Identifica>`, `<Ementa>` e `<Texto>` em CDATA. `sha256=5bc10a021da47367c59d11e4f368c6a51a55c8c2b424370b1f9385866cd17195`. |
| `revogacao_ficam.txt` | `tools/atos_cache/0c7b7b57914229140b4be33e566b2cabc3f5725c.html` (`sha256=ced873eb…`) | Trecho real com `Ficam revogadas as disposições...`; espaço normalizado. |
| `revogacao_lista.txt` | `tools/atos_cache/0e3844dfa7127d255e69ecd5e43a4be10acce69f.html` (`sha256=b140804e…`) | Lista `Revogam-se: I – (VETADO); II – a Lei nº 6.575...`; exercita veto. |
| `revogacao_disposicoes.txt` | `tools/atos_cache/03c608c04bf174c769967e775eb9e9e25801cf32.html` (`sha256=2dfc50ab…`) | Cláusula padrão `Revogam-se as disposições em contrário`. |
| `vigencia_prazo.txt` | `tools/atos_cache/0e3844dfa7127d255e69ecd5e43a4be10acce69f.html` (`sha256=b140804e…`) | `após decorridos cento e cinquenta dias`. |
| `vigencia_imediata.txt` | `tools/atos_cache/042c8c03ed35e39341a8b93dc22aeaa0bd9c5384.html` (`sha256=446d9638…`) | `na data de sua publicação`. |

## Estado das fontes em 27/11/2026 (registrado, não inferido)

- **INLABS:** o portal responde na home, mas `logar.php` e `index.php` devolvem
  HTTP 404 com a página “Sistema em Manutenção”. A própria home aponta para
  `https://www.in.gov.br/acesso-a-informacao/dados-abertos/base-de-dados`.
- **Portal do DOU (`www.in.gov.br`):** HTTP 502 (“Bad Gateway”) na rota de
  dados abertos. Já `pesquisa.in.gov.br`, pelo `cjhttp` com User-Agent do
  projeto, responde HTTP 200 — mas a URL dos eventos abre um *frameset* cujo
  visualizador é um servlet de PDF com `captchafield=firstAccess`. Ou seja, a
  página é alcançável, **mas não há texto machine-readable extraível sem
  captcha**; nenhum texto foi inferido a partir dela.
- Consequência para a Fase B: o conector está implementado e testado com o
  payload real, mas a recuperação em massa fica **explicitamente bloqueada**
  até a fonte voltar. Nenhum texto foi inventado para compensar.

## Pendências de fixture (registradas, não inventadas)

- **OAI-PMH do LexML:** a URL exata do serviço não foi confirmada nesta captura.
  A `Parte-4-Coleta-de-Metadados.pdf` (link oficial em
  `https://projeto.lexml.gov.br/`) descreve o protocolo, o esquema
  `lexml_oai.xsd` e um identificador de exemplo
  (`oai:ssinf.senado.gov.br:njur/102415`), mas **não publica uma URL base viva**
  do agregador. Nenhum endpoint será inventado; a integração fica como lacuna
  explícita até confirmação em fonte oficial.
- **Câmara v2:** fixture de proposições entrará com a Fase E, após conferência no swagger oficial.
- **ZIP completo do INLABS:** o XML da matéria está congelado; o contêiner ZIP é
  montado nos testes a partir dele (o formato ZIP não é dado jurídico).
