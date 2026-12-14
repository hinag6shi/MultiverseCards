#!/usr/bin/env python3
"""Проверка тем Git commits по Conventional Commits 1.0.0."""
import re
import subprocess
import sys

TYPES = 'feat|fix|refactor|test|docs|ci|build|chore|perf|style|revert'
PATTERN = re.compile(rf'^(?:{TYPES})(?:\([a-z][a-z0-9-]*\))?!?: .+')

def check(message):
    subject = message.splitlines()[0] if message else ''
    return bool(PATTERN.fullmatch(subject) or subject.startswith('Merge ') or subject.startswith('Revert '))

def main():
    if len(sys.argv) > 1:
        messages = [open(sys.argv[1], encoding='utf-8').read()]
    else:
        commits = subprocess.check_output(['git', 'rev-list', 'HEAD'], text=True).splitlines()
        messages = [subprocess.check_output(['git', 'show', '-s', '--format=%B', c], text=True) for c in commits]
    invalid = [m.splitlines()[0] if m else '(пусто)' for m in messages if not check(m)]
    for subject in invalid:
        print(f'Некорректная тема: {subject}', file=sys.stderr)
    print(f'Проверено сообщений: {len(messages)}; ошибок: {len(invalid)}')
    return bool(invalid)

if __name__ == '__main__':
    sys.exit(main())
