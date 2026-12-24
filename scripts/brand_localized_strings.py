#!/usr/bin/env python3
"""Brand user-visible localized app strings without changing resource identifiers."""

from __future__ import annotations

import re
from pathlib import Path

RESOURCE_ROOT = Path("PipePipeClient/app/src/main/res")
STRING_FILE = re.compile(r"values[^/]*")
STRING_TAG = re.compile(r"(<string(?=[\s>])[^>]*>)(.*?)(</string>)", re.DOTALL)
ITEM_TAG = re.compile(r"(<item(?=[\s>])[^>]*>)(.*?)(</item>)", re.DOTALL)
NAME_ATTR = re.compile(r'\bname="([^"]+)"')

TEXT_OVERRIDES = {
    "app_name": "Muzik QI Pro",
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

BRAND_WORDS = re.compile(r"(?:PipePipe|NewPipe)", re.IGNORECASE)


def transform(path: Path) -> bool:
    original = path.read_text(encoding="utf-8")
    changed = False

    def replace_string(match: re.Match[str]) -> str:
        nonlocal changed
        open_tag, value, close_tag = match.groups()
        name_match = NAME_ATTR.search(open_tag)
        name = name_match.group(1) if name_match else ""

        if name in TEXT_OVERRIDES:
            new_value = TEXT_OVERRIDES[name]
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
    return changed


def main() -> int:
    if not RESOURCE_ROOT.is_dir():
        raise SystemExit(f"Android resources directory not found: {RESOURCE_ROOT}")

    changed_files = []
    for folder in sorted(RESOURCE_ROOT.iterdir()):
        if folder.is_symlink():
            continue
        if folder.is_dir() and STRING_FILE.fullmatch(folder.name):
            target = folder / "strings.xml"
            if target.is_file() and transform(target):
                changed_files.append(target)

    print(f"Localized resource files branded: {len(changed_files)}")
    for path in changed_files:
        print(path.as_posix())
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
