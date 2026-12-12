#!/usr/bin/env python3
"""Validate Selka build identity, TV aliases and native payload. Requires SDK build-tools."""
import argparse
import hashlib
from pathlib import Path
import re
import subprocess
import zipfile

def require(condition,msg):
    if not condition:
        raise SystemExit(msg)

def signing_hash(bt,apk):
    data=subprocess.check_output([str(bt/'apksigner'),'verify','--verbose','--print-certs',str(apk)],text=True)
    result=re.findall(r'^Signer #\d+ certificate SHA-256 digest: ([a-fA-F0-9]{64})$',data,re.MULTILINE)
    require(len(result)==1,'Expected one APK signer')
    return result[0].lower()

def attr(block,key):
    match=re.search(r':'+re.escape(key)+r'\(0x[0-9a-f]+\)=("[^"]+"|[^\s]+)',block)
    return match.group(1).strip('"') if match else None

def elements(xml,name):
    lines=xml.splitlines()
    for i,line in enumerate(lines):
        if line.strip().startswith('E: '+name+' '):
            depth=len(line)-len(line.lstrip())
            end=i+1
            while end<len(lines) and len(lines[end])-len(lines[end].lstrip())>depth:
                end+=1
            yield '\n'.join(lines[i:end])

def native(path):
    with zipfile.ZipFile(path) as z:
        names=z.namelist()
        require(len(set(names))==len(names),'Duplicate APK entries')
        libs=[n for n in names if n.startswith('lib/') and n.endswith('.so')]
        require({n.split('/')[1] for n in libs}=={'armeabi-v7a'},'Expected exactly armeabi-v7a')
        for name in libs:
            with z.open(name) as f: h=f.read(20)
            require(h[:6]==b'\x7fELF\x01\x01' and int.from_bytes(h[18:20],'little')==40,'Not ELF32 ARM: '+name)
        return {n:hashlib.sha256(z.read(n)).hexdigest() for n in names if n in libs or n.endswith('.onnx')}

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('apk',type=Path)
    p.add_argument('--bt',type=Path,required=True,help='build-tools/36.0.0 directory')
    p.add_argument('--package',default='app.tubio.debug')
    p.add_argument('--baseline',type=Path)
    p.add_argument('--nondebuggable',action='store_true')
    p.add_argument('--same-signer',action='store_true')
    opts=p.parse_args()
    if opts.same_signer and not opts.baseline: p.error('--same-signer requires --baseline')
    cert=signing_hash(opts.bt,opts.apk)
    print('Signer SHA-256:',cert)
    xml=subprocess.check_output([str(opts.bt/'aapt2'),'dump','xmltree',str(opts.apk),'--file','AndroidManifest.xml'],text=True)
    require(re.search(r'\bA: package="'+re.escape(opts.package)+r'"',xml),'Package mismatch')
    require(attr(xml,'minSdkVersion')=='26','Minimum API mismatch')
    dbg=attr(xml,'debuggable')
    print('Debuggable:',dbg,'targetSdk:',attr(xml,'targetSdkVersion'))
    if opts.nondebuggable: require(dbg in ('false',None),'Expected non-debuggable APK')
    aliases={attr(el,'name'):el for el in elements(xml,'activity-alias')}
    for name,enabled in [('SelkaLauncher','true'),('YoutubeStyleLauncher','false')]:
        block=aliases.get('app.tubio.expressive.'+name,'')
        require(attr(block,'enabled')==enabled and attr(block,'exported')=='true',name+': missing or wrong activation')
        require((attr(block,'targetActivity') or '').endswith('.ui.main.SplashActivity'),name+': bad target')
        require(any('android.intent.action.MAIN' in f and 'android.intent.category.LEANBACK_LAUNCHER' in f for f in elements(block,'intent-filter')),name+': missing MAIN + LEANBACK')
    payload=native(opts.apk)
    print('Verified TV aliases and ELF32 ARM payload:',len(payload),'native/model entries')
    if opts.baseline:
        base=native(opts.baseline)
        print('New native/model entries:',sorted(set(payload)-set(base)))
        print('Changed native/model entries:',sorted(n for n in base.keys() & payload.keys() if base[n]!=payload[n]))
        require(not (base.keys()-payload.keys()),'Missing payload: '+str(sorted(base.keys()-payload.keys())))
        match=signing_hash(opts.bt,opts.baseline)==cert
        print('Same signing certificate as baseline:',match)
        if opts.same_signer: require(match,'Cannot treat as an in-place upgrade with this signer')
    print('APK checks passed; runtime and actual device update not tested.')
if __name__=='__main__': main()
