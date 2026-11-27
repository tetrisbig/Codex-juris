# Fixtures congelados — Fase A5 (v1.7)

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

## Pendências de fixture (registradas, não inventadas)

- **INLABS/XML:** o payload de uma edição completa (PDF/XML) ainda não foi congelado;
  a Fase B1 deve capturá-lo pela janela corrente antes de escrever o parser.
- **OAI-PMH do LexML:** a URL exata do serviço não foi confirmada nesta captura.
  Consultar `https://projeto.lexml.gov.br/` (Parte 4) antes de implementar o conector.
- **Câmara v2:** fixture de proposições entrará com a Fase E, após conferência no swagger oficial.
