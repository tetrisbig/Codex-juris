# ADR-001 — Jurisprudência e súmulas no CodexJuris

**Status:** AGUARDANDO APROVAÇÃO DO DONO — bloqueia qualquer implementação da Fase F.
**Data:** 2026-11-27 · **Fase:** F0 (decisão anterior à codificação).

## Contexto

O plano v1.7 (§2.8) registrou que nem STF nem STJ oferecem API REST pública
documentada de busca de acórdãos. Os portais oficiais existem, mas raspagem
sistemática tem custo alto de manutenção e risco jurídico/operacional. O app é
offline-first e sua vantagem é integridade documental, não volume de decisões.

## Opções consideradas

| Opção | Descrição | Vantagens | Riscos/custo |
|---|---|---|---|
| 1. Não incluir | Manter escopo atual e declarar limitação | Zero risco; zero manutenção | Usuário sem capa processual |
| 2. Capa processual + links profundos | DataJud (metadados/movimentações) e deep links para portais oficiais | Fonte pública oficial; sem texto inventado | DataJud não traz texto nem busca por conteúdo; exige manutenção de linkage |
| 3. Súmulas curadas pontualmente | Poucas súmulas revisadas manualmente, com fonte oficial e tese em texto livre | Alta precisão editorial | Trabalho humano contínuo; escalabilidade baixa |
| 4. Base indexada de terceiros | Serviço privado de acórdãos | Cobertura ampla | Custo recorrente; dependência externa; risco de deriva de dados |

## Recomendação inicial (não aprovada)

Começar pela **opção 2**: capa processual via DataJud + links profundos, com
invariantes iguais às do restante do sistema (zero texto sem evidência, zero
inferência de tese, amarração explícita norma/dispositivo). Só cogitar a opção 3
com curadoria nomeada; a opção 4 fica condicionada a orçamento aprovado.

## Critérios de aceite para F1 (somente após aprovação)

- Tabelas `juris_ref`/`precedent` ADD-only; nenhuma remoção de coluna.
- Badges "curado" e "oficial" distintos na UI.
- 100% das referências com `evidenceUrl` oficial conferida.
- Nenhuma tese inferida de ementa, metadado ou texto de terceiro.

## Decisão do dono

Pendente. Até que esta seção seja preenchida, **F1 não pode ser implementada**.
