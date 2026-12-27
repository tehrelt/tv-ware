#!/usr/bin/env python3
"""Build user-facing GitHub release notes for tv-launcher from commits."""

import re
import subprocess
import sys

SKIP_TYPES = {"docs", "test", "chore", "ci", "build", "style"}
SECTION_BY_TYPE = {
    "feat": "Новое",
    "fix": "Исправления",
    "perf": "Производительность",
}
DEFAULT_SECTION = "Улучшения"
SECTION_ORDER = ["Новое", "Улучшения", "Исправления", "Производительность"]

CONVENTIONAL = re.compile(r"^([a-zA-Z]+)(?:\([^)]*\))?!?:\s*(.+)$")
TRAILER = re.compile(r"^\s*Changelog:\s*(.+?)\s*$", re.IGNORECASE | re.MULTILINE)
RECORD_SEP = "\x1e"
FIELD_SEP = "\x1f"


def git(*args: str) -> str:
    return subprocess.check_output(
        ["git", *args], text=True, encoding="utf-8", errors="replace"
    )


def has_commit(ref: str) -> bool:
    result = subprocess.run(
        ["git", "rev-parse", "--verify", "--quiet", f"{ref}^{{commit}}"],
        stdout=subprocess.DEVNULL,
        stderr=subprocess.DEVNULL,
    )
    return result.returncode == 0


def collect_commits(previous_tag: str | None) -> str:
    revision = "HEAD"
    if previous_tag:
        if not has_commit(previous_tag):
            return ""
        revision = f"{previous_tag}..HEAD"
    return git(
        "log",
        "--no-merges",
        f"--format=%s{FIELD_SEP}%b{RECORD_SEP}",
        revision,
        "--",
        "tv-launcher",
    )


def build_notes(previous_tag: str | None) -> str:
    sections: dict[str, list[str]] = {name: [] for name in SECTION_ORDER}
    seen: set[str] = set()
    for raw in collect_commits(previous_tag).split(RECORD_SEP):
        raw = raw.strip()
        if not raw:
            continue
        subject, _, body = raw.partition(FIELD_SEP)
        subject = subject.strip()
        match = CONVENTIONAL.match(subject)
        commit_type = match.group(1).lower() if match else None
        trailer = TRAILER.search(body)
        if trailer:
            text = trailer.group(1).strip()
        else:
            if commit_type in SKIP_TYPES:
                continue
            text = match.group(2).strip() if match else subject
        if not text or text in seen:
            continue
        seen.add(text)
        section = SECTION_BY_TYPE.get(commit_type, DEFAULT_SECTION)
        sections[section].append(text[0].upper() + text[1:])

    blocks = []
    for section in SECTION_ORDER:
        items = sections[section]
        if items:
            lines = [f"### {section}"] + [f"- {item}" for item in items]
            blocks.append("\n".join(lines))
    return "\n\n".join(blocks)


def main() -> None:
    previous_tag = sys.argv[1] if len(sys.argv) > 1 and sys.argv[1].strip() else None
    notes = build_notes(previous_tag)
    if notes:
        print(notes)


if __name__ == "__main__":
    main()
