"""Fail if any pictographic emoji is found in source code, UI strings, website, or changelogs."""
import os
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
EMOJI_RE = re.compile(r'[\U00010000-\U0010ffff]', flags=re.UNICODE)
SCAN_ROOTS = ('app', 'core', 'wear', 'desktop', 'ios', 'web/app/src', 'web/extension', 'site', 'fastlane', 'docs/releases')
SKIP_PARTS = {'build', 'dist', 'node_modules', '.gradle', '.output', '.wxt', 'Photos-1-001', 'third_party', 'fixtures'}
EXTENSIONS = {'.kt', '.java', '.xml', '.swift', '.ts', '.tsx', '.js', '.jsx', '.html', '.json', '.css', '.md', '.txt', '.yml', '.yaml', '.plist', '.strings'}


def main() -> int:
    violations: list[str] = []
    for rel in SCAN_ROOTS:
        base = ROOT / rel
        if not base.exists():
            continue
        for path in base.rglob('*'):
            if not path.is_file() or path.suffix.lower() not in EXTENSIONS:
                continue
            if any(part in SKIP_PARTS for part in path.parts):
                continue
            text = path.read_text(encoding='utf-8', errors='ignore')
            for lineno, line in enumerate(text.splitlines(), 1):
                found = EMOJI_RE.findall(line)
                if found:
                    violations.append(f"{path.relative_to(ROOT)}:{lineno}: {''.join(sorted(set(found)))}")
    if violations:
        print('Emoji policy check failed. Remove emojis from these files:')
        for v in violations:
            print('  ' + v)
        return 1
    print('Emoji policy check passed: 0 emojis found.')
    return 0


if __name__ == '__main__':
    sys.exit(main())
