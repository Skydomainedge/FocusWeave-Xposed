#!/usr/bin/env python3
"""Verify that active Markdown documentation contains no broken relative file links."""
from pathlib import Path
import re
import sys
from urllib.parse import unquote

ROOT = Path(__file__).resolve().parents[1]
LINK_RE = re.compile(r'!?\[[^\]]*\]\(([^)\s]+)(?:\s+"[^"]*")?\)')

ACTIVE_DOCS = [
    ROOT / 'README.md',
    ROOT / 'README_EN.md',
    ROOT / 'CHANGELOG.md',
    ROOT / 'THIRD_PARTY_NOTICES.md',
]
ACTIVE_DOCS.extend(sorted((ROOT / 'docs').glob('*.md')))
ACTIVE_DOCS.extend(sorted((ROOT / 'docs/releases').glob('*.md')))


def main() -> int:
    checked = 0
    errors = []
    for doc in ACTIVE_DOCS:
        if not doc.is_file():
            errors.append(f'missing expected active doc: {doc.relative_to(ROOT)}')
            continue
        text = doc.read_text(encoding='utf-8')
        # Strip fenced code blocks so code examples do not trigger false positives.
        cleaned = re.sub(r'```.*?```', '', text, flags=re.DOTALL)
        for match in LINK_RE.finditer(cleaned):
            raw = match.group(1).strip()
            if not raw or raw.startswith(('#', 'http://', 'https://', 'mailto:', 'file://')):
                continue
            target_part = unquote(raw.split('#', 1)[0])
            if not target_part:
                continue
            checked += 1
            resolved = (doc.parent / target_part).resolve()
            if not resolved.exists():
                errors.append(f'{doc.relative_to(ROOT)} -> broken link: {raw}')
    if errors:
        for err in errors:
            print('FAIL:', err, file=sys.stderr)
        return 1
    print(f'PASS docs link check: {len(ACTIVE_DOCS)} files, {checked} relative links verified')
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
