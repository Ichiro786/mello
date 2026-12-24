#!/usr/bin/env python3
"""Verify measured Lite output without installing it or touching any signing key."""
import hashlib, json, re, subprocess, sys, zipfile
from pathlib import Path

apk, bt = map(Path, sys.argv[1:3])
abi = sys.argv[3] if len(sys.argv) > 3 else 'armeabi-v7a'
elf_class, machine = {'armeabi-v7a': (1, 40), 'arm64-v8a': (2, 183)}[abi]
assert apk.name.endswith('.apk') and apk.is_file() and not apk.is_symlink()
badging = subprocess.check_output([bt/'aapt2','dump','badging',apk], text=True, timeout=60)
assert re.search(r"^package: name='io\.github\.ichiro786\.mello' versionCode='\d+' versionName='[^']+'",badging,re.M), 'Not the Mello Android TV package'
assert re.search(rf"^native-code: '{re.escape(abi)}'\s*$",badging,re.M), f'Not dedicated {abi}'
assert re.search(r"^leanback-launchable-activity:",badging,re.M), 'No Android TV launcher'
with zipfile.ZipFile(apk) as z:
    fs=z.infolist()
    paths={x.filename for x in fs}
    assert len(paths)==len(fs), 'Duplicate ZIP entries'
    assert all(not n.lower().endswith('.onnx') and 'onnxruntime' not in n.lower() for n in paths), 'Optional ML payload still present'
    assert f'lib/{abi}/libj2v8.so' in paths, 'Retained playback component missing'
    assert f'lib/{abi}/libconvx_analysis.so' in paths, 'Retained native analyzer missing'
    for n in paths:
        if n.startswith('lib/') and n.endswith('.so'):
            assert n.startswith(f'lib/{abi}/')
            h=z.open(n).read(20)
            assert h[:7]==b'\x7fELF'+bytes((elf_class,1,1)) and int.from_bytes(h[18:20], 'little')==machine, n
assert subprocess.run([bt/'apksigner','verify',apk],stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL).returncode != 0, 'Build was unexpectedly signed'
with apk.open('rb') as f:
    sha=hashlib.file_digest(f,'sha256').hexdigest()
size=apk.stat().st_size
base=101027071 if abi == "armeabi-v7a" else None
assert size < 75_000_000, ('Unexpectedly large Lite result',size)
print(json.dumps(dict(apk=apk.name,abi=abi,bytes=size,base_signed_apk_bytes=base,
                      bytes_below_signed_rc1=base-size if base is not None else None,sha256=sha,onnx_files=0,
                      signing='unsigned',runtime_tested=False),sort_keys=True))
