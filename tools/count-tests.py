#!/usr/bin/env python3
"""Summarise JUnit XML results per suite; fail if any test failed or none ran."""
import sys, xml.etree.ElementTree as ET
from pathlib import Path

total = failed = 0
for root in map(Path, sys.argv[1:]):
    if not any(root.glob('*.xml')):
        print(f'No results in {root}'); sys.exit(1)
    for f in sorted(root.glob('*.xml')):
        s = ET.parse(f).getroot()
        n, bad = int(s.get('tests')), int(s.get('failures')) + int(s.get('errors'))
        total += n; failed += bad
        print(f"- {s.get('name')}: {n}" + (f" ({bad} failed)" if bad else ''))
print(f"\nTotal: {total} tests, {failed} failed")
sys.exit(1 if failed or not total else 0)
