# Relatório C — Cobertura documental por norma (v1.6)

Cobertura real medida nos assets gerados, sem estimativa. "Entradas no
histórico" conta as chaves de `history.json` agrupadas por `normUid`
(dispositivos com histórico), enquanto "Versões" conta as versões dentro dessas
entradas. As duas colunas são diferentes e não devem ser confundidas.

Classificação heurística, baseada apenas na fração de versões com texto
confirmado: **boa** ≥ 70%, **parcial** 40–69%, **insuficiente** < 40%.
Ela descreve documentação recuperada, não correção jurídica.

| Norma | Artigos no asset | Entradas no histórico | Eventos | Versões | Com texto | `EVENT_ONLY` | Índice | Classificação |
|---|---:|---:|---:|---:|---:|---:|---:|---|
| CLT (Del 5.452/1943) | 1.007 | 604 | 2.073 | 1.953 | 904 | 1.049 | 46% | parcial |
| CF/88 | 285 | 162 | 722 | 679 | 430 | 249 | 63% | parcial |
| CC (Lei 10.406/2002) | 2.082 | 182 | 394 | 463 | 312 | 151 | 67% | parcial |
| CP (Del 2.848/1940) | 426 | 263 | 607 | 692 | 437 | 255 | 63% | parcial |
| CTN (Lei 5.172/1966) | 231 | 67 | 151 | 146 | 105 | 41 | 72% | boa |
| CDC (Lei 8.078/1990) | 130 | 25 | 157 | 149 | 44 | 105 | 30% | insuficiente |
| CPC (Lei 13.105/2015) | 1.074 | 38 | 70 | 77 | 66 | 11 | 86% | boa |
| CPP (Del 3.689/1941) | 846 | 177 | 441 | 380 | 281 | 99 | 74% | boa |
| CTB (Lei 9.503/1997) | 390 | 172 | 559 | 613 | 354 | 259 | 58% | parcial |
| LINDB (Del 4.657/1942) | 30 | 14 | 39 | 28 | 26 | 2 | 93% | boa |
| ECA (Lei 8.069/1990) | 329 | 152 | 334 | 384 | 247 | 137 | 64% | parcial |
| EPI (Lei 10.741/2003) | 118 | 72 | 111 | 172 | 159 | 13 | 92% | boa |
| LMP (Lei 11.340/2006) | 46 | 11 | 63 | 30 | 26 | 4 | 87% | boa |
| LD (Lei 11.343/2006) | 100 | 32 | 81 | 84 | 46 | 38 | 55% | parcial |
| LAI (Lei 12.527/2011) | 49 | 3 | 9 | 6 | 4 | 2 | 67% | parcial |
| LGPD (Lei 13.709/2018) | 79 | 30 | 138 | 141 | 59 | 82 | 42% | parcial |
| NLL (Lei 14.133/2021) | 196 | 15 | 93 | 47 | 28 | 19 | 60% | parcial |
| LEP (Lei 7.210/1984) | 219 | 51 | 124 | 135 | 89 | 46 | 66% | parcial |
| LIA (Lei 8.429/1992) | 35 | 30 | 167 | 151 | 64 | 87 | 42% | parcial |
| LJE (Lei 9.099/1995) | 99 | 14 | 20 | 26 | 23 | 3 | 88% | boa |

## Totais

- **20 normas**, **7.771 artigos** nos assets e **2.114 entradas** com histórico.
- **6.353 eventos oficiais**, todos com publicação localizada e ID único.
- **6.356 versões**, das quais **3.704 (58%)** com texto e **2.652 (42%)**
  `EVENT_ONLY`.
- **733 atos alteradores** consultados; **264 documentos** com redação
  localizada (241 via Normas.leg.br, 23 via Planalto); **469 sem documento**.
- **243 associações ambíguas** e **564 subdivisões sem correspondência** não
  receberam texto.
- **193 revogações** permaneceram sem texto, inclusive cláusulas `Revoga-se`
  rejeitadas como redação.

## Fontes e exceções

- Ordem de prioridade documental: Planalto (original e atos), Normas.leg.br
  (atos estruturados), com Senado/DOU para eventos e publicação. Câmara e LexML
  não foram usados como fonte de redação nesta geração.
- Lei Maria da Penha: o texto do LawCodex/br estava corrompido; a compilação
  vigente foi obtida da Normas.leg.br e a substituição está declarada no
  frontmatter. Nenhuma redação intermediária foi inferida.
- Texto compilado vigente nunca é apresentado como redação intermediária.
