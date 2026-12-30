# Ciclo21

App Android nativo de acompanhamento de uso do Ciclo 21, escrito em Java puro (`android.*`), sem Gradle, Kotlin, WebView, AndroidX ou bibliotecas externas.

## Recursos

- **Registro e edição de horário:** marque que tomou a pílula a qualquer momento (inclusive antes do horário habitual) e toque no registro para editar o horário.
- **Histórico mensal:** tela dedicada com resumo do mês (doses corretas, atrasos, esquecidos) e taxa de aderência.
- **Lembrete 3h antes e alarme:** notificação diária cerca de 3 horas antes do horário definido e alarme configurável em tela cheia.
- **Modo contínuo e com pausas:** calcula a data prevista de início ao informar a semana de pausa (com confirmação e edição manual no calendário). Dias da semana de pausa não contam como atraso nem esquecimento, e alertas/notificações ficam pausados nesse período.
- **Configurações dedicadas:** ajuste horário habitual, ative/desative alertas e lembrete prévio, alterne o tema Monokai Pro (escuro/claro) e teste alarme/notificação sem alterar seu registro ou histórico.
- **Backup e portabilidade:** Auto Backup nativo do Android (`BackupAgent`) e exportação/importação JSON (v3) via Storage Access Framework.

## Compilação (Debian 12+)

Na raiz do projeto (ou dentro da pasta onde estiverem `Makefile`, `AndroidManifest.xml` e `Ciclo21.java`), execute:

```bash
make
```

O `Makefile` baixa automaticamente o Eclipse Temurin JDK 17 e o Android SDK 35 dentro da pasta `.build/` e compila o app usando `aapt2`, `javac`, `d8`, `zipalign` e `apksigner`.

### Comandos úteis

```bash
make debug      # Compila o APK de depuração (.build/out/app-debug.apk)
make release    # Compila o APK de release (.build/out/app-release.apk)
make install    # Compila e instala via adb
make log        # Exibe logs do app via adb logcat
make clean      # Remove arquivos temporários e APKs gerados
make distclean  # Remove toda a pasta .build/
```

## Releases, GitHub Pages e Wiki

O workflow `.github/workflows/release.yml` automatiza:

- Compilação do APK de release e publicação em [GitHub Releases](https://github.com/jukaze/ciclo21/releases/latest) a cada push em `main`/`master`, tag `v*` ou execução manual (com suporte a assinatura customizada via secrets `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` e `KEY_PASSWORD`).
- Publicação da página `index.html` no GitHub Pages (na primeira vez, ative em **Settings → Pages → Source: GitHub Actions**).
- Sincronização dos arquivos `wiki/*.md` na aba **Wiki** via job `sync-wiki` a cada push em `main` ou execução manual (crie a primeira página da Wiki pelo GitHub uma única vez para inicializar o repositório `.wiki.git`).

## Versionamento e Notas de Release

O projeto segue o formato **`major.regular.minor`**:

- **major:** alterações significativas, novas funções ou remoção de funções (`[major]` ou `feat!:`).
- **regular:** alterações menos significativas (`[regular]` ou `feat:`).
- **minor:** correções de bugs (padrão em pushes para `main`/`master`).

Cada release inclui a lista de mudanças (com itens relacionados agrupados em sublistas) e a seção de **Bugs corrigidos** — lidas de [`CHANGELOG.md`](CHANGELOG.md) quando a versão estiver documentada lá, ou geradas automaticamente a partir dos commits e subitens (`- ...`) desde a release anterior.

Também é possível publicar uma versão específica criando uma tag `v<major>.<regular>.<minor>` ou informando `bump` / `version` manualmente no GitHub Actions.

## Estrutura

```text
.
├── AndroidManifest.xml
├── Ciclo21.java
├── Makefile
├── index.html
├── .github/workflows/release.yml
├── wiki/
├── CHANGELOG.md
├── README.md
└── LICENSE
```

## Licença

Este projeto está em **domínio público** sob os termos da [Unlicense](LICENSE).
