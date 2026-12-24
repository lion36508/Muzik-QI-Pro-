#!/usr/bin/env python3
"""Brand user-visible Android strings while preserving translated copy."""

from __future__ import annotations

import re
import subprocess
from pathlib import Path

RESOURCE_ROOT = Path("PipePipeClient/app/src/main/res")
STRING_FILE = re.compile(r"values[^/]*")
STRING_TAG = re.compile(r"(<string(?=[\s>])[^>]*>)(.*?)(</string>)", re.DOTALL)
ITEM_TAG = re.compile(r"(<item(?=[\s>])[^>]*>)(.*?)(</item>)", re.DOTALL)
NAME_ATTR = re.compile(r'\bname="([^"]+)"')

# This commit is the intact upstream translation baseline, before the first
# automated brand pass. It is in the checked-out main history (fetch-depth: 0).
TRANSLATION_BASELINE_COMMIT = "0523a2069e03612537f2f8a154bf153e81d9d8c8"

TEXT_OVERRIDES = {
    "app_name": "Muzik QI Pro",
    "app_description_new": (
        "An open-source Android app for discovering and playing videos from YouTube, "
        "Bilibili and other supported services."
    ),
    "copy_for_github": "Copy error report",
    "error_report_button_text": "Copy or share the error report.",
    "error_report_open_github_notice": "You can copy or share this report when requesting help.",
    "error_priority_notice": "Include a clear description and the steps that led to the error when sharing this report.",
    "error_report_open_issue_button_text": "Copy report",
    "error_report_open_issue_button_text_new": "Copy report",
    "proxy_token_summary": "Paste an access token here if one is available. Keep it private.",
    "youtube_login_warning_message": (
        "YouTube sign-in has playback limitations. Sign in only when an access restriction "
        "requires it. If extraction or playback fails while signed in, try signing out and "
        "share the copied error report with support."
    ),
    "export_data_to_newpipe_title": "Export compatible backup",
    "export_data_to_newpipe_summary": "Export a backup in a compatible format.",
    "plugins_add_awesome_repository": "Browse community plugin repositories.",
    "unable_to_decode_summary": (
        "Your device lacks the required hardware decoders to play this video. "
        "Try another compatible video player or download the video for offline playback."
    ),
    "view_on_github": "Project details",
    "settings_category_proxy_title": "Proxy settings",
    "donation_title": "Project information",
    "donation_encouragement": "Muzik QI Pro is maintained as an independent open-source project.",
    "donation_dialog_title": "Project information",
    "donation_dialog_message": "Muzik QI Pro is maintained as an independent open-source project.",
    "subscription_kofi_title": "Project information",
    "sponsor_promote": "Project information",
    "contribution_title": "Project information",
    "contribution_encouragement": "Muzik QI Pro is maintained as an independent open-source project.",
}

# Restore these values from the original locale file for translated folders.
RESTORE_TRANSLATIONS = set(TEXT_OVERRIDES) - {
    "app_name",
    "settings_category_proxy_title",
}

# These names describe a compatible export format or an upstream repository.
PRESERVE_UPSTREAM_TERMS = {
    "export_data_to_newpipe_title",
    "export_data_to_newpipe_summary",
    "plugins_add_awesome_repository",
    "view_on_github",
}

COPY_REPORT_TRANSLATIONS = {
    "values-ar": "نسخ تقرير الخطأ",
    "values-bn-rIN": "ত্রুটি প্রতিবেদন কপি করুন",
    "values-de": "Fehlerbericht kopieren",
    "values-es": "Copiar informe de error",
    "values-fr": "Copier le rapport d’erreur",
    "values-hi": "स्वरूपित रिपोर्ट कॉपी करें",
    "values-it": "Copia il rapporto di errore",
    "values-ja": "エラーレポートをコピー",
    "values-ko": "오류 보고서 복사",
    "values-nl": "Foutrapport kopiëren",
    "values-pt-rBR": "Copiar relatório de erro",
    "values-ru": "Копировать отчёт об ошибке",
    "values-tr": "Hata raporunu kopyala",
    "values-uk": "Копіювати звіт про помилку",
    "values-zh-rCN": "复制错误报告",
    "values-zh-rTW": "複製錯誤報告",
}

PROXY_TITLE_TRANSLATIONS = {
    "values-ar": "إعدادات الوكيل",
    "values-bn-rIN": "প্রক্সি সেটিংস",
    "values-de": "Proxy-Einstellungen",
    "values-es": "Configuración del proxy",
    "values-fr": "Paramètres du proxy",
    "values-hi": "प्रॉक्सी सेटिंग्स",
    "values-it": "Impostazioni proxy",
    "values-ja": "プロキシ設定",
    "values-ko": "프록시 설정",
    "values-nl": "Proxy-instellingen",
    "values-pt-rBR": "Configurações de proxy",
    "values-ru": "Настройки прокси",
    "values-tr": "Proxy ayarları",
    "values-uk": "Налаштування проксі",
    "values-zh-rCN": "代理设置",
    "values-zh-rTW": "代理設定",
}

BRAND_WORDS = re.compile(r"(?:PipePipe|NewPipe)", re.IGNORECASE)


def resource_values(xml: str) -> dict[str, str]:
    values: dict[str, str] = {}
    for match in STRING_TAG.finditer(xml):
        name_match = NAME_ATTR.search(match.group(1))
        if name_match:
            values[name_match.group(1)] = match.group(2)
    return values


def original_locale_values(path: Path) -> dict[str, str]:
    revision = f"{TRANSLATION_BASELINE_COMMIT}:{path.as_posix()}"
    result = subprocess.run(
        ["git", "show", revision],
        check=False,
        capture_output=True,
        text=True,
        encoding="utf-8",
    )
    if result.returncode != 0:
        print(f"Warning: no original locale file found for {path}")
        return {}
    return resource_values(result.stdout)


def remove_final_update_support_paragraph(value: str) -> str:
    # The final paragraph in upstream translations directed users to GitHub.
    # Keep the localized explanation and numbered reasons, dropping only that tail.
    parts = re.split(r"\\n\\n", value)
    if len(parts) >= 3:
        return r"\n\n".join(parts[:-1])
    return value


def transform(path: Path) -> tuple[bool, int]:
    original = path.read_text(encoding="utf-8")
    locale = path.parent.name
    is_default_locale = locale == "values"
    source_values = {} if is_default_locale else original_locale_values(path)
    restored_values = 0
    changed = False

    def replace_string(match: re.Match[str]) -> str:
        nonlocal changed, restored_values
        open_tag, value, close_tag = match.groups()
        name_match = NAME_ATTR.search(open_tag)
        name = name_match.group(1) if name_match else ""

        if name == "app_name":
            new_value = "Muzik QI Pro"
        elif name == "copy_for_github":
            if is_default_locale:
                new_value = TEXT_OVERRIDES[name]
            else:
                original_copy = source_values.get(name, value)
                new_value = COPY_REPORT_TRANSLATIONS.get(locale, original_copy)
                if locale not in COPY_REPORT_TRANSLATIONS and re.search(
                    r"GitHub", original_copy, re.IGNORECASE
                ):
                    new_value = "Copy error report"
        elif name == "settings_category_proxy_title":
            if is_default_locale:
                new_value = TEXT_OVERRIDES[name]
            else:
                original_title = source_values.get(name, value)
                new_value = PROXY_TITLE_TRANSLATIONS.get(locale, original_title)
                if locale not in PROXY_TITLE_TRANSLATIONS:
                    # Strip a translated "(Supporters)" suffix without replacing the
                    # locale's own wording for Proxy with English.
                    new_value = re.sub(
                        r"\s*[（(][^（）()]{0,36}[）)]\s*$", "", original_title
                    )
        elif is_default_locale and name in TEXT_OVERRIDES:
            new_value = TEXT_OVERRIDES[name]
        elif not is_default_locale and name in RESTORE_TRANSLATIONS:
            original_value = source_values.get(name)
            if original_value is None:
                new_value = value
            else:
                restored_values += 1
                new_value = original_value
            if name == "youtube_login_warning_message" and original_value is not None:
                new_value = remove_final_update_support_paragraph(new_value)
            if original_value is not None and name not in PRESERVE_UPSTREAM_TERMS:
                new_value = BRAND_WORDS.sub("Muzik QI Pro", new_value)
        elif name == "licenses_intro":
            # Keep upstream component names intact for legal/source attribution.
            new_value = (
                value.replace("Muzik QI ProClient", "PipePipeClient")
                .replace("Muzik QI ProExtractor", "PipePipeExtractor")
                .replace("NewPipeClient", "PipePipeClient")
                .replace("NewPipeExtractor", "PipePipeExtractor")
            )
        else:
            new_value = BRAND_WORDS.sub("Muzik QI Pro", value)

        if new_value != value:
            changed = True
        return open_tag + new_value + close_tag

    updated = STRING_TAG.sub(replace_string, original)
    updated = ITEM_TAG.sub(replace_string, updated)
    if changed:
        path.write_text(updated, encoding="utf-8")
    return changed, restored_values


def main() -> int:
    if not RESOURCE_ROOT.is_dir():
        raise SystemExit(f"Android resources directory not found: {RESOURCE_ROOT}")

    # Verify both Git history access and XML resource extraction before any
    # translated file is rewritten. A silent empty baseline must never pass.
    baseline_probe = original_locale_values(
        RESOURCE_ROOT / "values-hi" / "strings.xml"
    ).get("copy_for_github")
    if not baseline_probe or "रिपोर्ट" not in baseline_probe:
        raise SystemExit(
            "Could not read the original Hindi translation from Git history; "
            "refusing to replace translations with English."
        )

    changed_files = []
    total_restored_values = 0
    for folder in sorted(RESOURCE_ROOT.iterdir()):
        if folder.is_symlink():
            continue
        if folder.is_dir() and STRING_FILE.fullmatch(folder.name):
            target = folder / "strings.xml"
            if target.is_file():
                changed, restored = transform(target)
                total_restored_values += restored
                if changed:
                    changed_files.append(target)

    if total_restored_values == 0:
        raise SystemExit(
            "No translated values were restored from the source baseline; "
            "refusing to produce a build with fallback English copy."
        )

    print(f"Localized resource files branded: {len(changed_files)}")
    print(f"Translated resource values restored: {total_restored_values}")
    for path in changed_files:
        print(path.as_posix())
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
