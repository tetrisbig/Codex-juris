# CodexJuris 1.6 — entrega por LAN

Servidor: `python3 -m http.server 8080 --bind 0.0.0.0` (já em execução),
diretório servido: `dist/`.

## Downloads

| Arquivo | Link | Tamanho |
|---|---|---|
| APK (instalar no Android) | http://192.168.1.102:8080/CodexJuris-1.6.apk | 16 MB |
| Código-fonte | http://192.168.1.102:8080/CodexJuris-1.6-src.zip | 3,3 MB |
| Pacote completo (APK + fonte + assets + docs + geradores) | http://192.168.1.102:8080/CodexJuris-1.6-tudo.zip | 22 MB |
| Este índice | http://192.168.1.102:8080/INDICE-v1.6.md | — |
| Arquitetura e dados | http://192.168.1.102:8080/ARQUITETURA_E_DADOS.md | — |
| Checksums | http://192.168.1.102:8080/CHECKSUMS-v1.6.txt | — |

## Instalação

1. No Android, abra o link do APK (Wi-Fi na mesma rede).
2. Permita "instalar fontes desconhecidos" para o navegador.
3. Instale. O app funciona **sem rede** depois da instalação.

> O APK é assinado em modo **debug**. Para atualizar sobre a v1.5, desinstale
> a versão antiga se o sistema exigir (a assinatura é a mesma do projeto de
> desenvolvimento; o banco local é migrado para v3 sem perda de notas/favoritos).

## Verificação de integridade

```sh
sha256sum -c CHECKSUMS-v1.6.txt
```

| Arquivo | SHA-256 |
|---|---|
| `CodexJuris-1.6.apk` | `15e745d7b563beeaaad073148ecff1411c0b63c19384fad12d475882f9bd076c` |
| `CodexJuris-1.6-src.zip` | `b8738ac4d40f0e8f84f66cc479be4fd04f4dc07331816eb47d1b719d88d8affb` |
| `CodexJuris-1.6-tudo.zip` | `2a3d7ebb72059fb77e17a3b95be5a5caa0feda31c339a2b56a1d31abd4927579` |

## Validação executada

- `sh gradlew :app:testDebugUnitTest :app:assembleDebug --offline --rerun-tasks` → sucesso.
- 43 testes Kotlin (parser, FTS, modelo, esquema v3, diff) → 0 falhas.
- `python3 -m unittest discover -s tools/tests -p 'test_*.py' -v` → 22 testes, 0 falhas.
- `python3 tools/audit_sqlite.py` → `integrity_check = ok`,
  `foreign_key_check = []`, migração v1→v3 preservou dados locais.
- Contrato JSON 1.6, regressões CP 110/150 e CF 12, separação de datas,
  ausência de texto em `EVENT_ONLY` e rejeição de cláusulas de revogação
  (`Revoga-se`, `(Revogado)`) como redação — verificados.

## Escopo

20 normas, 7.771 artigos, 6.353 eventos oficiais, 6.356 versões com histórico.
Relatórios A (correções), B (banco) e C (cobertura) em `docs/`. Limitações em
`docs/HISTORICO_LEGISLATIVO.md` e `docs/GERACAO_RELATORIO.md`.
