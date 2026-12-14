#!/usr/bin/env python3
"""APK size gate: the change APK may grow over the main baseline by at most the budget.

usage: size-gate.py <baseline-dir> <change-dir> [budget-bytes]
The budget defaults to MELLO_SIZE_BUDGET or 2,500,000 bytes, the allowance for Phase 1 while the
old engine and Media3 ship side by side. Later phases are expected to shrink the APK, at which
point the budget should go negative (a required saving).
"""
import os, sys
from pathlib import Path

def apk(d):
    found = sorted(Path(d).rglob('*.apk'))
    if not found:
        sys.exit(f'No APK in {d}')
    return found[0]

base, change = apk(sys.argv[1]), apk(sys.argv[2])
budget = int(sys.argv[3]) if len(sys.argv) > 3 else int(os.environ.get('MELLO_SIZE_BUDGET', '2500000'))
b, c = base.stat().st_size, change.stat().st_size
delta = c - b
ok = delta <= budget
print('### APK size gate')
print(f'| | file | bytes |\n|---|---|---|\n| baseline | `{base.name}` | {b:,} |\n| change | `{change.name}` | {c:,} |')
print(f'\nDelta: {delta:+,} bytes ({delta / 1e6:+.2f} MB); budget {budget:+,} bytes: {"PASS" if ok else "FAIL"}')
sys.exit(0 if ok else 1)
