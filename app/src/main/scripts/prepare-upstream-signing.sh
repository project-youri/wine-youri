#!/usr/bin/env bash
set -euo pipefail
umask 077
sign_dir="${RUNNER_TEMP:?}/ludashi-debug-signing"
mkdir -p "$sign_dir"

# Reuse the same host debug key from main for every Ludashi build.
gh api "repos/${GITHUB_REPOSITORY}/git/blobs/e706c776ed74de44f61b16695263459e83075163" --jq .content \
    | base64 --decode > "$sign_dir/winehost-debug.keystore"
keytool -list -storetype PKCS12 -keystore "$sign_dir/winehost-debug.keystore" \
    -storepass android -alias winehost >/dev/null
{
    echo "LUDASHI_KEYSTORE_PATH=$sign_dir/winehost-debug.keystore"
    echo 'LUDASHI_STORE_PASSWORD=android'
    echo 'LUDASHI_KEY_ALIAS=winehost'
    echo 'LUDASHI_KEY_PASSWORD=android'
} >> "${GITHUB_ENV:?}"
