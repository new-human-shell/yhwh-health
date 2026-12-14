PREFIX ?= $(HOME)/.local
ADB ?= adb
NAME := yhwh-health
APK := build/outputs/apk/debug/yhwh-health-debug.apk
GRADLE_CHECK := testDebugUnitTest
APK_PUBLISHER_REPO ?= https://github.com/the-third-mountain/yhwh.git
APK_PUBLISHER_SOURCE ?= $(if $(wildcard ../yhwh/bin/publish-yhwh-apk),$(abspath ../yhwh),$(CURDIR)/src/yhwh)
APK_TOOLS_REPO ?= https://github.com/thedynamiclinker/the-third-mountain.git

.PHONY: build check install uninstall device apk-publish publish-apk
build: deps
	$(call gradle,assembleDebug)

check: deps
	$(call gradle,$(GRADLE_CHECK))

define gradle
@if test -f /etc/NIXOS && test -z "$${ANDROID_HOME}$${ANDROID_SDK_ROOT}" && command -v nix-shell >/dev/null; then \
	nix-shell shell.nix --run './gradlew $(1)'; \
else \
	test -n "$${ANDROID_HOME}$${ANDROID_SDK_ROOT}" || { echo 'Install Android SDK platform 36 and set ANDROID_HOME or ANDROID_SDK_ROOT.' >&2; exit 1; }; \
	./gradlew $(1); \
fi
endef

install: build
	install -Dm755 "bin/$(NAME)" "$(DESTDIR)$(PREFIX)/bin/$(NAME)"
	install -Dm644 "$(APK)" "$(DESTDIR)$(PREFIX)/share/$(NAME)/$(NAME)-debug.apk"

device: build
	"$(ADB)" install -r "$(APK)"

apk-publish: build
	@if test ! -d "$(APK_PUBLISHER_SOURCE)" && test "$(APK_PUBLISHER_SOURCE)" = "$(CURDIR)/src/yhwh"; then \
		mkdir -p src && git clone --depth 1 --branch master -- "$(APK_PUBLISHER_REPO)" "$(APK_PUBLISHER_SOURCE)"; \
	fi
	@test -x "$(APK_PUBLISHER_SOURCE)/bin/publish-yhwh-apk" \
		|| { echo 'Set APK_PUBLISHER_SOURCE to a yhwh checkout with bin/publish-yhwh-apk.' >&2; exit 1; }
	@if test "$(APK_PUBLISHER_SOURCE)" = "$(CURDIR)/src/yhwh" && test ! -e src/the-third-mountain; then \
		git clone --depth 1 --branch master -- "$(APK_TOOLS_REPO)" src/the-third-mountain; \
	fi
	"$(APK_PUBLISHER_SOURCE)/bin/publish-yhwh-apk" health "$(APK)"

publish-apk: apk-publish

uninstall:
	rm -f "$(DESTDIR)$(PREFIX)/bin/$(NAME)" "$(DESTDIR)$(PREFIX)/share/$(NAME)/$(NAME)-debug.apk"

EL_SOURCE ?= $(CURDIR)/src/yhwh-el
EL_REPO ?= https://github.com/the-third-mountain/yhwh-el.git
EL_REF ?= master
export YHWH_EL_SOURCE := $(abspath $(EL_SOURCE))

.PHONY: deps
deps:
	@if test ! -d "$(EL_SOURCE)" && test "$(EL_SOURCE)" = "$(CURDIR)/src/yhwh-el"; then \
		mkdir -p src && git clone --depth 1 --branch "$(EL_REF)" -- "$(EL_REPO)" "$(EL_SOURCE)"; \
	fi
	@test -f "$(EL_SOURCE)/etc/default/words.json" && test -f "$(EL_SOURCE)/include/yhwh-profile-pic-paleo-2.png" \
		|| { echo 'Set EL_SOURCE to a yhwh-el checkout with its words and brand image.' >&2; exit 1; }


.PHONY: db
db: ; @cat -- README.md
