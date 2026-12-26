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
      --exclude='strings.xml' --exclude='QPlayTikTokShorts.kt'; then
    echo "Browser-free check failed: embedded browser symbols found in app/extractor sources." >&2
    exit 1
  fi
done

# A single narrowly scoped exception embeds TikTok's official player. Keep it
# isolated from extractors and prohibit arbitrary JS bridges, browser tabs,
# cookie injection, file access, or custom page loading in that component.
TIKTOK_EMBED="$ROOT/PipePipeClient/app/src/main/java/org/schabi/newpipe/QPlayTikTokShorts.kt"
if [[ ! -f "$TIKTOK_EMBED" ]] || ! grep -Fq 'https://www.tiktok.com/player/v1/' "$TIKTOK_EMBED"; then
  echo "TikTok embed exception is missing its official player origin." >&2
  exit 1
fi
if grep -nE 'addJavascriptInterface|CookieManager|CookieSyncManager|CustomTabs(Intent)?|loadData(WithBaseURL)?\(|setWebContentsDebuggingEnabled\(true\)|setAllowFileAccess\(true\)|allowFileAccess[[:space:]]*=[[:space:]]*true' "$TIKTOK_EMBED"; then
  echo "TikTok embed guard failed: unsafe WebView capability found." >&2
  exit 1
fi

if grep -RInE 'new[[:space:]]+Intent[[:space:]]*\([^)]*ACTION_VIEW|Intent[[:space:]]*\([^)]*ACTION_VIEW' \
    "$ROOT/PipePipeClient/app/src/main/java" --include='*.java' --include='*.kt'; then
  echo "Browser-free check failed: an external ACTION_VIEW intent constructor was added." >&2
  exit 1
fi
if grep -nE 'androidx\.(webkit|browser)' "$ROOT/PipePipeClient/app/build.gradle"; then
  echo "Browser-free check failed: Android browser dependency remains." >&2
  exit 1
fi

# Android's TextureView rejects background drawables on Android 11. Keep all
# letterbox/background painting in the Compose parent, never on the TextureView.
# setOpaque(false) controls transparency; it is not a background setter.
PLAYER_SHELL="$ROOT/PipePipeClient/app/src/main/java/org/schabi/newpipe/MuzikMainActivity.kt"
python3 - "$PLAYER_SHELL" <<'PY'
import pathlib
import re
import sys

source = pathlib.Path(sys.argv[1]).read_text(encoding="utf-8")
background_setters = (
    r"TextureView\s*\([^)]*\)\s*\.\s*apply\s*\{[^}]*\bsetBackground(?:Resource)?\s*\(",
    r"TextureView\s*\([^)]*\)\s*\.\s*apply\s*\{[^}]*\bbackground\s*=",
    r"TextureView\s*\([^)]*\)\s*\.\s*setBackground(?:Resource)?\s*\(",
)
for pattern in background_setters:
    match = re.search(pattern, source, flags=re.DOTALL)
    if match:
        line = source.count("\\n", 0, match.start()) + 1
        print(
            f"{line}: TextureView background setter found; paint letterboxing in the Compose parent.",
            file=sys.stderr,
        )
        sys.exit(1)
PY
echo "Browser-free source and launch checks passed."
