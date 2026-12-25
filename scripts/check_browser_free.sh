#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SCAN_ROOTS=(
  "$ROOT/PipePipeClient/app/src/main"
  "$ROOT/PipePipeExtractor/extractor/src/main"
)
FORBIDDEN='android\.webkit\.(WebView|WebViewClient|WebSettings|CookieManager|CookieSyncManager|WebResourceRequest|WebResourceResponse|WebViewClientCompat)|androidx\.webkit|androidx\.browser\.customtabs|WebView|CustomTabs(Intent)?'
for source_root in "${SCAN_ROOTS[@]}"; do
  if grep -RInE "$FORBIDDEN" "$source_root" \
      --include='*.java' --include='*.kt' --include='*.xml' --include='*.gradle' --include='*.kts' \
      --exclude='strings.xml'; then
    echo "Browser-free check failed: embedded browser symbols found in app/extractor sources." >&2
    exit 1
  fi
done
if grep -RInE 'new[[:space:]]+Intent[[:space:]]*\([^)]*ACTION_VIEW|Intent[[:space:]]*\([^)]*ACTION_VIEW' \
    "$ROOT/PipePipeClient/app/src/main/java" --include='*.java' --include='*.kt'; then
  echo "Browser-free check failed: an external ACTION_VIEW intent constructor was added." >&2
  exit 1
fi
if grep -nE 'androidx\.(webkit|browser)' "$ROOT/PipePipeClient/app/build.gradle"; then
  echo "Browser-free check failed: Android browser dependency remains." >&2
  exit 1
fi
echo "Browser-free source and launch checks passed."
