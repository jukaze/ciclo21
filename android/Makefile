SHELL := /bin/bash
.DEFAULT_GOAL := debug

ROOT_DIR          := $(CURDIR)
BUILD_DIR         := $(ROOT_DIR)/.build
TMP_BASE          := $(BUILD_DIR)/tmp
FAKE_HOME         := $(BUILD_DIR)/user-home
OUT_DIR           := $(BUILD_DIR)/out

JAVA_SRC          := $(ROOT_DIR)/Ciclo21.java
MANIFEST          := $(ROOT_DIR)/AndroidManifest.xml

LOCAL_JDK_DIR     := $(BUILD_DIR)/jdk17
ARCH_RAW          := $(shell uname -m)
JDK_ARCH          := $(if $(filter aarch64 arm64,$(ARCH_RAW)),aarch64,x64)
JDK_URL           := https://api.adoptium.net/v3/binary/latest/17/ga/linux/$(JDK_ARCH)/jdk/hotspot/normal/eclipse

ANDROID_HOME      ?= $(BUILD_DIR)/android-sdk
ANDROID_USER_HOME := $(BUILD_DIR)/android-user-home
CMDLINE_DIR       := $(ANDROID_HOME)/cmdline-tools/latest
CMDLINE_URL       := https://dl.google.com/android/repository/commandlinetools-linux_latest.zip
SDKMANAGER        := $(CMDLINE_DIR)/bin/sdkmanager
ADB               := $(ANDROID_HOME)/platform-tools/adb

COMPILE_SDK       := 35
MIN_SDK           := 35
TARGET_SDK        := 35
# Formato de versão: major.regular.minor (major=funções/mudanças grandes, regular=mudanças menores, minor=correções)
VERSION_CODE      := 20000
VERSION_NAME      := 2.0.0
BUILD_TOOLS       := 35.0.0

BUILD_TOOLS_DIR   := $(ANDROID_HOME)/build-tools/$(BUILD_TOOLS)
AAPT2             := $(BUILD_TOOLS_DIR)/aapt2
ZIPALIGN          := $(BUILD_TOOLS_DIR)/zipalign
D8_JAR            := $(BUILD_TOOLS_DIR)/lib/d8.jar
APKSIGNER_JAR     := $(BUILD_TOOLS_DIR)/lib/apksigner.jar
ANDROID_JAR       := $(ANDROID_HOME)/platforms/android-$(COMPILE_SDK)/android.jar

MAX_HEAP          := 384m

KEYSTORE          ?= $(BUILD_DIR)/debug.keystore
KEY_ALIAS         ?= androiddebugkey
KEY_PASS          ?= android
KEYSTORE_PASS     ?= $(KEY_PASS)

DEBUG_APK         := $(OUT_DIR)/app-debug.apk
RELEASE_APK       := $(OUT_DIR)/app-release.apk

SYSTEM_JAVA_HOME  := $(shell [ -n "$$JAVA_HOME" ] && [ -x "$$JAVA_HOME/bin/javac" ] && echo "$$JAVA_HOME" || (command -v javac >/dev/null 2>&1 && dirname $$(dirname $$(readlink -f $$(command -v javac)))))
JAVA_HOME_AUTO    = $(shell if [ -x "$(LOCAL_JDK_DIR)/bin/javac" ]; then echo "$(LOCAL_JDK_DIR)"; elif [ -n "$(SYSTEM_JAVA_HOME)" ] && [ -x "$(SYSTEM_JAVA_HOME)/bin/javac" ]; then echo "$(SYSTEM_JAVA_HOME)"; fi)

.PHONY: help setup init-dirs install-deps install-jdk install-sdk keystore build debug release install log clean distclean

help: ## Mostra os comandos disponíveis
	@echo "Ciclo21 (Java puro / sem Gradle)"
	@grep -E '^[a-zA-Z_-]+:.*?## ' $(MAKEFILE_LIST) | awk 'BEGIN {FS = ":.*?## "}; {printf "  \033[36m%-14s\033[0m %s\n", $$1, $$2}'

init-dirs:
	@mkdir -p "$(BUILD_DIR)" "$(TMP_BASE)" "$(FAKE_HOME)/.android" "$(ANDROID_HOME)" "$(ANDROID_USER_HOME)" "$(OUT_DIR)"

setup: install-deps init-dirs install-jdk install-sdk keystore ## Configura Temurin JDK 17 e Android SDK 35 em .build/

install-deps: ## Instala utilitários base no Debian 12+
	sudo apt-get update
	sudo apt-get install -y curl unzip zip tar ca-certificates

install-jdk: init-dirs ## Baixa Eclipse Temurin JDK 17 portátil em .build/jdk17
	@if [ ! -x "$(LOCAL_JDK_DIR)/bin/javac" ] && [ -z "$(SYSTEM_JAVA_HOME)" ]; then \
		set -euo pipefail; \
		TMP_TAR=$$(mktemp -p "$(TMP_BASE)" jdk17-XXXXXX.tar.gz); \
		TMP_DIR=$$(mktemp -d -p "$(TMP_BASE)" jdk17-XXXXXX); \
		trap 'rm -rf "$$TMP_TAR" "$$TMP_DIR"' EXIT; \
		echo "==> Baixando Eclipse Temurin JDK 17 ($(JDK_ARCH))..."; \
		curl -fL --retry 3 -o "$$TMP_TAR" "$(JDK_URL)"; \
		tar -xzf "$$TMP_TAR" -C "$$TMP_DIR"; \
		EXTRACTED=$$(find "$$TMP_DIR" -mindepth 1 -maxdepth 1 -type d | head -n 1); \
		rm -rf "$(LOCAL_JDK_DIR)"; \
		mv "$$EXTRACTED" "$(LOCAL_JDK_DIR)"; \
	fi

install-sdk: init-dirs install-jdk ## Instala Android SDK 35 e adb em .build/android-sdk
	@if [ ! -x "$(SDKMANAGER)" ]; then \
		set -euo pipefail; \
		mkdir -p "$(ANDROID_HOME)/cmdline-tools"; \
		TMP_ZIP=$$(mktemp -p "$(TMP_BASE)" cmdline-XXXXXX.zip); \
		TMP_DIR=$$(mktemp -d -p "$(TMP_BASE)" cmdline-XXXXXX); \
		trap 'rm -rf "$$TMP_ZIP" "$$TMP_DIR"' EXIT; \
		echo "==> Baixando Android Command-line Tools..."; \
		curl -fL --retry 3 -o "$$TMP_ZIP" "$(CMDLINE_URL)"; \
		unzip -q -o "$$TMP_ZIP" -d "$$TMP_DIR"; \
		rm -rf "$(CMDLINE_DIR)"; \
		mv "$$TMP_DIR/cmdline-tools" "$(CMDLINE_DIR)"; \
	fi
	@if [ ! -f "$(ANDROID_JAR)" ] || [ ! -x "$(AAPT2)" ] || [ ! -f "$(D8_JAR)" ]; then \
		set -euo pipefail; \
		JAVA_HOME="$(JAVA_HOME_AUTO)"; \
		if [ -z "$$JAVA_HOME" ]; then echo "Erro: JDK nao encontrado"; exit 1; fi; \
		export JAVA_HOME PATH="$$JAVA_HOME/bin:$$PATH" HOME="$(FAKE_HOME)" TMPDIR="$(TMP_BASE)" ANDROID_HOME="$(ANDROID_HOME)" ANDROID_SDK_ROOT="$(ANDROID_HOME)" ANDROID_USER_HOME="$(ANDROID_USER_HOME)"; \
		yes | "$(SDKMANAGER)" --sdk_root="$(ANDROID_HOME)" --licenses >/dev/null || true; \
		"$(SDKMANAGER)" --sdk_root="$(ANDROID_HOME)" "platform-tools" "platforms;android-$(COMPILE_SDK)" "build-tools;$(BUILD_TOOLS)"; \
	fi

keystore: init-dirs install-jdk ## Gera .build/debug.keystore localmente
	@if [ ! -f "$(KEYSTORE)" ]; then \
		set -euo pipefail; \
		JAVA_HOME="$(JAVA_HOME_AUTO)"; \
		HOME="$(FAKE_HOME)" TMPDIR="$(TMP_BASE)" "$$JAVA_HOME/bin/keytool" \
			-J-Xmx$(MAX_HEAP) -J-Duser.home="$(FAKE_HOME)" \
			-genkeypair -keystore "$(KEYSTORE)" -storepass "$(KEYSTORE_PASS)" -keypass "$(KEY_PASS)" \
			-alias "$(KEY_ALIAS)" -keyalg RSA -keysize 2048 -validity 10000 \
			-dname "CN=Ciclo21 Debug,O=Ciclo21,C=BR"; \
	fi

build: debug ## Alias para 'make debug'

define write_res
	@mkdir -p "$(1)/values" "$(1)/drawable" "$(1)/xml"
	@printf '%s\n' \
		'<?xml version="1.0" encoding="utf-8"?>' \
		'<resources>' \
		'    <string name="app_name">Ciclo21</string>' \
		'    <style name="Theme.Ciclo21" parent="@android:style/Theme.DeviceDefault.NoActionBar">' \
		'        <item name="android:windowBackground">#19181A</item>' \
		'        <item name="android:windowNoTitle">true</item>' \
		'        <item name="android:windowActionBar">false</item>' \
		'        <item name="android:statusBarColor">@android:color/transparent</item>' \
		'        <item name="android:navigationBarColor">@android:color/transparent</item>' \
		'    </style>' \
		'</resources>' \
		> "$(1)/values/app.xml"
	@printf '%s\n' \
		'<?xml version="1.0" encoding="utf-8"?>' \
		'<vector xmlns:android="http://schemas.android.com/apk/res/android"' \
		'    android:width="108dp"' \
		'    android:height="108dp"' \
		'    android:viewportWidth="108"' \
		'    android:viewportHeight="108">' \
		'    <path' \
		'        android:fillColor="#19181A"' \
		'        android:pathData="M0,0h108v108h-108z" />' \
		'    <path' \
		'        android:fillColor="#FF6188"' \
		'        android:pathData="M54,28c14.36,0 26,11.64 26,26s-11.64,26 -26,26 -26,-11.64 -26,-26 11.64,-26 26,-26z" />' \
		'    <path' \
		'        android:fillColor="#19181A"' \
		'        android:pathData="M54,35c10.49,0 19,8.51 19,19s-8.51,19 -19,19 -19,-8.51 -19,-19 8.51,-19 19,-19z" />' \
		'    <path' \
		'        android:fillColor="#A9DC76"' \
		'        android:pathData="M43,54c0,-3.87 3.13,-7 7,-7h8c3.87,0 7,3.13 7,7s-3.13,7 -7,7h-8c-3.87,0 -7,-3.13 -7,-7z" />' \
		'</vector>' \
		> "$(1)/drawable/ic_launcher.xml"
	@printf '%s\n' \
		'<?xml version="1.0" encoding="utf-8"?>' \
		'<vector xmlns:android="http://schemas.android.com/apk/res/android"' \
		'    android:width="24dp"' \
		'    android:height="24dp"' \
		'    android:viewportWidth="24"' \
		'    android:viewportHeight="24">' \
		'    <path' \
		'        android:fillColor="#FFFFFF"' \
		'        android:pathData="M12,2C6.48,2 2,6.48 2,12s4.48,10 10,10 10,-4.48 10,-10S17.52,2 12,2zM16.5,14.5h-9c-1.38,0 -2.5,-1.12 -2.5,-2.5s1.12,-2.5 2.5,-2.5h9c1.38,0 2.5,1.12 2.5,2.5s-1.12,2.5 -2.5,2.5z" />' \
		'</vector>' \
		> "$(1)/drawable/ic_notification.xml"
	@printf '%s\n' \
		'<?xml version="1.0" encoding="utf-8"?>' \
		'<full-backup-content>' \
		'    <include domain="sharedpref" path="ciclo21_prefs.xml" />' \
		'    <include domain="file" path="ciclo21_data.json" />' \
		'</full-backup-content>' \
		> "$(1)/xml/backup_rules.xml"
	@printf '%s\n' \
		'<?xml version="1.0" encoding="utf-8"?>' \
		'<data-extraction-rules>' \
		'    <cloud-backup>' \
		'        <include domain="sharedpref" path="ciclo21_prefs.xml" />' \
		'        <include domain="file" path="ciclo21_data.json" />' \
		'    </cloud-backup>' \
		'    <device-transfer>' \
		'        <include domain="sharedpref" path="ciclo21_prefs.xml" />' \
		'        <include domain="file" path="ciclo21_data.json" />' \
		'    </device-transfer>' \
		'</data-extraction-rules>' \
		> "$(1)/xml/data_extraction_rules.xml"
endef

define run_apk_pipeline
	$(call write_res,$(OUT_DIR)/$(1)/res)
	@set -euo pipefail; \
	JAVA_HOME="$(JAVA_HOME_AUTO)"; \
	if [ -z "$$JAVA_HOME" ]; then echo "Erro: JDK 17 nao encontrado"; exit 1; fi; \
	export JAVA_HOME PATH="$$JAVA_HOME/bin:$$PATH" HOME="$(FAKE_HOME)" TMPDIR="$(TMP_BASE)" ANDROID_USER_HOME="$(ANDROID_USER_HOME)"; \
	WORK="$(OUT_DIR)/$(1)"; \
	rm -rf "$$WORK/gen" "$$WORK/classes" "$$WORK/dex"; \
	mkdir -p "$$WORK/gen" "$$WORK/classes" "$$WORK/dex"; \
	"$(AAPT2)" compile --dir "$$WORK/res" -o "$$WORK/compiled_res.zip"; \
	"$(AAPT2)" link -o "$$WORK/base.apk" -I "$(ANDROID_JAR)" --manifest "$(MANIFEST)" \
		--java "$$WORK/gen" --min-sdk-version "$(MIN_SDK)" --target-sdk-version "$(TARGET_SDK)" \
		--version-code "$(VERSION_CODE)" --version-name "$(VERSION_NAME)" --auto-add-overlay \
		$(3) "$$WORK/compiled_res.zip"; \
	find "$$WORK/gen" -name '*.java' > "$$WORK/sources.txt"; \
	echo "$(JAVA_SRC)" >> "$$WORK/sources.txt"; \
	"$$JAVA_HOME/bin/javac" -J-Xmx$(MAX_HEAP) -J-Djava.io.tmpdir="$(TMP_BASE)" \
		-encoding UTF-8 --release 17 -cp "$(ANDROID_JAR)" -d "$$WORK/classes" @"$$WORK/sources.txt"; \
	"$$JAVA_HOME/bin/jar" -J-Xmx128m cf "$$WORK/classes.jar" -C "$$WORK/classes" .; \
	"$$JAVA_HOME/bin/java" -Xmx$(MAX_HEAP) -Djava.io.tmpdir="$(TMP_BASE)" \
		-cp "$(D8_JAR)" com.android.tools.r8.D8 --min-api "$(MIN_SDK)" $(4) \
		--lib "$(ANDROID_JAR)" --output "$$WORK/dex" "$$WORK/classes.jar"; \
	cp "$$WORK/base.apk" "$$WORK/unaligned.apk"; \
	(cd "$$WORK/dex" && zip -q -j -u "$$WORK/unaligned.apk" classes*.dex); \
	"$(ZIPALIGN)" -f -p 4 "$$WORK/unaligned.apk" "$$WORK/aligned.apk"; \
	"$$JAVA_HOME/bin/java" -Xmx$(MAX_HEAP) -Djava.io.tmpdir="$(TMP_BASE)" -Duser.home="$(FAKE_HOME)" \
		-jar "$(APKSIGNER_JAR)" sign --ks "$(KEYSTORE)" --ks-key-alias "$(KEY_ALIAS)" \
		--ks-pass "pass:$(KEYSTORE_PASS)" --key-pass "pass:$(KEY_PASS)" --out "$(2)" "$$WORK/aligned.apk"; \
	"$$JAVA_HOME/bin/java" -Xmx$(MAX_HEAP) -jar "$(APKSIGNER_JAR)" verify "$(2)"; \
	echo "==> APK ($(1)) pronto em: $(2)"
endef

debug: init-dirs install-jdk install-sdk keystore ## Compila APK Debug (target padrão)
	$(call run_apk_pipeline,debug,$(DEBUG_APK),--debug-mode,--debug)

release: init-dirs install-jdk install-sdk keystore ## Compila APK Release
	$(call run_apk_pipeline,release,$(RELEASE_APK),,--release)

install: debug ## Instala APK Debug via adb
	HOME="$(FAKE_HOME)" ANDROID_USER_HOME="$(ANDROID_USER_HOME)" "$(ADB)" install -r "$(DEBUG_APK)"

log: ## Mostra logs do app via adb logcat
	HOME="$(FAKE_HOME)" ANDROID_USER_HOME="$(ANDROID_USER_HOME)" "$(ADB)" logcat -s Ciclo21 AndroidRuntime:E

clean: ## Limpa saídas de compilação
	@rm -rf "$(OUT_DIR)" "$(TMP_BASE)"

distclean: clean ## Remove .build/ inteiro
	@rm -rf "$(BUILD_DIR)"
