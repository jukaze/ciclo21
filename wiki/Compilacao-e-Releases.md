# Compilação e Releases

## Arquitetura pura (sem Gradle)

O app Android foi desenvolvido em um único arquivo Java (`android/Ciclo21.java`) usando apenas APIs nativas do Android (`android.*`), sem Gradle, Kotlin, AndroidX ou WebView.

## Compilando localmente (Debian 12+ / Ubuntu)

Na pasta que contém o `Makefile`, `AndroidManifest.xml` e `Ciclo21.java` (ou `make -C android` a partir da raiz):

```bash
make
```

O `Makefile` baixa automaticamente o **Eclipse Temurin JDK 17** e o **Android SDK 35** para dentro de `.build/` e executa `aapt2`, `javac`, `d8`, `zipalign` e `apksigner`.

### Principais alvos do Makefile

- `make debug` — gera `.build/out/app-debug.apk`
- `make release` — gera `.build/out/app-release.apk`
- `make install` — compila e instala via `adb`
- `make clean` — limpa artefatos em `.build/out` e `.build/tmp`
- `make distclean` — remove toda a pasta `.build/`

## Versionamento (`major.regular.minor`)

- **`major`:** alterações significativas, novas funções ou remoção de funções (`[major]` ou `feat!:`).
- **`regular`:** alterações menos significativas (`[regular]` ou `feat:`).
- **`minor`:** correções de bugs (padrão em pushes para `main`/`master`).

O `VERSION_CODE` é calculado automaticamente como `major * 10000 + regular * 100 + minor`.

## Workflow do GitHub Actions

O arquivo `.github/workflows/release.yml` executa três jobs:

1. **`build-release`:** compila o APK de release, gera as notas estruturadas (com sublistas de mudanças e seção **Bugs corrigidos** a partir do `CHANGELOG.md` ou dos commits) e publica em [GitHub Releases](https://github.com/jukaze/ciclo21/releases/latest).
2. **`deploy-pages`:** publica o arquivo único `index.html` no GitHub Pages.
3. **`sync-wiki`:** sincroniza todos os arquivos `wiki/*.md` com a aba **Wiki** do repositório a cada push em `main` ou execução manual.

### Assinatura com Keystore Personalizada (Secrets)

Para assinar o APK de release com sua própria chave nos Actions (em vez da chave auto-gerada), configure os seguintes secrets em **Settings → Secrets and variables → Actions**:

- **`KEYSTORE_BASE64`**: arquivo `.jks` ou `.keystore` codificado em base64 (`base64 -w 0 minhachave.keystore`).
- **`KEYSTORE_PASSWORD`**: senha da keystore (`storepass`).
- **`KEY_ALIAS`**: alias da chave dentro da keystore.
- **`KEY_PASSWORD`**: senha da chave (`keypass`). Opcional caso seja idêntica a `KEYSTORE_PASSWORD`.
