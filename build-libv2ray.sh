#!/usr/bin/env bash
set -euo pipefail

readonly REPO_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
readonly LIB_DIR="$REPO_DIR/AndroidLibXrayLite"
readonly APP_LIBS="$REPO_DIR/V2rayNG/app/libs"
mkdir -p "$REPO_DIR/build" "$APP_LIBS"
work_dir="$(mktemp -d "$REPO_DIR/build/telecom-native.XXXXXXXX")"
readonly XRAY_DIR="$work_dir/xray-core"
readonly MODULE_DIR="$work_dir/androidlib"
trap 'rm -rf "$work_dir"' EXIT
export GOWORK=off
# Do not let git apply scope the patch paths to the parent Android repository.
export GIT_CEILING_DIRECTORIES="$work_dir"
export ANDROID_NDK_HOME="${NDK_HOME:-${ANDROID_NDK_HOME:?Set NDK_HOME or ANDROID_NDK_HOME}}"

# Resolve the upstream gitlink's exact Xray source and verify it against go.sum.
# Patch private copies only. A failed build leaves the module cache and old AAR intact.
mkdir -p "$MODULE_DIR" "$XRAY_DIR"
cp "$LIB_DIR"/{go.mod,go.sum,libv2ray_*.go} "$MODULE_DIR/"
cp -R "$LIB_DIR/assets" "$MODULE_DIR/"
(
    cd "$MODULE_DIR"
    go mod download github.com/xtls/xray-core
    cmp go.sum "$LIB_DIR/go.sum"
    source_dir="$(go list -m -f '{{.Dir}}' github.com/xtls/xray-core)"
    test -f "$source_dir/go.mod"
    cp -R "$source_dir/." "$XRAY_DIR/"
    chmod -R u+w "$XRAY_DIR"
    git apply "$REPO_DIR/patches/androidlib-delay.patch"
    test -s libv2ray_main_test.go
    go mod edit -replace=github.com/xtls/xray-core="$XRAY_DIR"

    # Upstream ships two assets. Pin the fork's third bundled database to the
    # same bytes as 2.3.7.7 so a fresh install does not depend on a moving URL.
    asset=assets/geoip-only-cn-private.dat
    curl -fsSL --retry 3 --connect-timeout 15 \
        "https://raw.githubusercontent.com/ztyawc/AndroidLibXrayLite/b75b58b88f36436d0cf0fe20bce35e56f0ba42e2/$asset" -o "$asset"
    echo "3295035a28ee4e925a190796b0609c650d162ad4cb004ed6fed7b0329338bbe6  $asset" | sha256sum -c -
)
(
    cd "$XRAY_DIR"
    for patch in http-connect-custom-host cmcc-private-socks cmcc-udp qyproxy-cn2 \
        qyproxy-primary plaintext-vless-trojan uu-custom-sni vk-s6; do
        git apply "$REPO_DIR/patches/xray-core-$patch.patch"
    done
    go test -race ./proxy/http ./proxy/socks ./proxy/qyproxy/... ./proxy/uusni ./proxy/vks6
    go test -race ./infra/conf -run '^(TestSocks|TestQyProxy|TestVLess|TestTrojan|TestPlaintextVlessTrojan|TestUuSni|TestVkS6)'
)
(
    cd "$MODULE_DIR"
    go test -race .
    gomobile init
    gomobile bind -target=android/arm64 -androidapi 24 -trimpath \
        -ldflags='-s -w -buildid= -checklinkname=0' -o "$work_dir/libv2ray.aar" ./
)
test -s "$work_dir/libv2ray.aar"
mv -f "$work_dir/libv2ray.aar" "$APP_LIBS/libv2ray.aar"
