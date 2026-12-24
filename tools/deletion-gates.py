#!/usr/bin/env python3
"""Deletion-gate ledger (Phase 0 skeleton). Report only: it never fails the build.

A legacy module may be deleted only when every condition of its gate has evidence. Conditions
checked from the source tree are evaluated here; device evidence (TV runs) is recorded in
docs/deletion-gates.json by a person, never inferred from CI or an emulator.
"""
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
LEDGER = ROOT / 'docs' / 'deletion-gates.json'

def exists(p):
    return (ROOT / p).exists()

def grep(path, needle):
    p = ROOT / path
    return p.exists() and needle in p.read_text(encoding='utf-8', errors='replace')

GATES = {
    'ExoPlayer 2.10 fork (exoplayer-amzn-2.10.6)': [
        ('Media3 SABR source exists in core/player', lambda: exists('core/player/src/main/java/app/mello/player/sabr/SabrMediaSource.java')),
        ('SABR test sources present', lambda: exists('core/player/src/test/java/app/mello/player/sabr/DefaultSabrChunkSourceTest.java')),
        ('Reference set passes on TCL (TV evidence)', None),
        ('Reference set passes on Sony Bravia 2 (TV evidence)', None),
        ('Media3 not worse than legacy on either TV (TV evidence)', None),
        ('Fullscreen player uses core:player', lambda: grep('smarttubetv/src/main/java/com/liskovsoft/smartyoutubetv2/tv/ui/playback/PlaybackFragment.java', 'MelloPlayerEngine')),
    ],
    'Leanback BrowseFragment / legacy browse UI': [
        ('Compose browse covers every legacy row and action', None),
        ('D-pad Back/focus parity verified on both TVs (TV evidence)', None),
    ],
    'Cronet': [
        ('OkHttp vs Cronet measured on both TVs (TV evidence)', None),
    ],
    'FFmpeg (nextlib) in Music': [
        ('Codec need measured on both TVs (TV evidence)', None),
    ],
}

def main():
    evidence = json.loads(LEDGER.read_text()) if LEDGER.exists() else {}
    print('### Deletion gates (report only)')
    for gate, conditions in GATES.items():
        rows, met = [], 0
        for name, check in conditions:
            if check is None:
                ok = bool(evidence.get(gate, {}).get(name))
                src = 'recorded' if ok else 'needs TV evidence'
            else:
                ok = bool(check())
                src = 'tree'
            met += ok
            rows.append(f'  - [{"x" if ok else " "}] {name} ({src})')
        print(f'- **{gate}**: {met}/{len(conditions)} {"OPEN" if met == len(conditions) else "closed"}')
        print('\n'.join(rows))

if __name__ == '__main__':
    main()
