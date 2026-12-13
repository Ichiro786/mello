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

PREVIEW_CERTS = {
    'd0b1049eadec9730a86bde44961f516ce44d7b7e2c7bf728bea01dd59bba0b75',
    '7e048cafeabf0a121e16efb57a61bd5857734d4a4d5614cfe28459a27e6a6618',
    'af9f9b7d7ef355cb9ef86ee587fdb4a2a64906183156ce115a2abc7ca51e7423',
}

def parse_signer(data, expected=None):
    result=re.findall(r'^Signer #\d+ certificate SHA-256 digest: ([a-fA-F0-9]{64})$',data,re.MULTILINE)
    require(len(result)==1,'Expected one APK signer')
    cert=result[0].lower()
    if expected is not None:
        require(re.findall(r'^Number of signers: (.*)$',data,re.M)==['1'],'Missing or multiple APK signers')
        require(re.search(r'^Signer #1 certificate SHA-256 digest: ',data,re.M),'Expected signer #1 fingerprint')
        names=re.findall(r'^Signer #1 certificate DN: (.+)$',data,re.M)
        require(len(names)==1 and names[0].strip(),'Expected one signer DN')
        require(not re.search(r'android\s+debug',names[0],re.I),'Android Debug certificate forbidden')
        require(cert not in PREVIEW_CERTS,'Preview certificate forbidden')
        require(cert==expected.lower(),'Unexpected release signing certificate')
        require(re.search(r'^Verified using v2 scheme \(APK Signature Scheme v2\): true$',data,re.M),
                'Expected APK Signature Scheme v2 for API 26')
    return cert

def signing_hash(bt,apk,expected=None):
    data=subprocess.check_output([str(bt/'apksigner'),'verify','--verbose','--print-certs',str(apk)],text=True)
    return parse_signer(data,expected)

def release_options(opts):
    supplied=(opts.version_code,opts.version_name,opts.cert_sha256)
    if not opts.release:
        require(all(v is None for v in supplied),'Release identity options require --release')
        return
    require(opts.package and all(v is not None for v in supplied),
            '--release requires --package, --version-code, --version-name and --cert-sha256')
    require(re.fullmatch(r'[a-z][a-z0-9_]*(?:\.[a-z][a-z0-9_]*)+',opts.package)
            and set(opts.package.split('.')) & {'selka','selkatv'}
            and not set(opts.package.split('.')) & {'tubio','debug','preview','test','youtube'},
            'Expected a separate Selka application ID')
    require(0<opts.version_code<=2100000000,'Invalid release version code')
    require(re.fullmatch(r'[A-Za-z0-9][A-Za-z0-9._+~-]*',opts.version_name)
            and not re.search(r'debug|preview',opts.version_name,re.I),'Invalid release version name')
    require(re.fullmatch(r'[0-9a-fA-F]{64}',opts.cert_sha256),'Expected 64 hexadecimal certificate SHA-256 digits')

def release_version(bt,apk,package):
    output=subprocess.check_output([str(bt/'aapt2'),'dump','badging',str(apk)],text=True)
    records=[line for line in output.splitlines() if line.startswith('package:')]
    require(len(records)==1,'Missing or ambiguous APK package')
    match=re.match(r"^package: name='([^']+)' versionCode='([0-9]+)' versionName='([^']+)'(?: |$)",records[0])
    require(match and match[1]==package,'Unexpected release package or badging format')
    require('application-debuggable' not in output.splitlines(),'Release APK is debuggable')
    return int(match[2]),match[3]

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
    p.add_argument('--package')
    p.add_argument('--release',action='store_true',help='Fail closed against an independently pinned Selka release identity')
    p.add_argument('--cert-sha256',help='Expected release signer certificate digest (not APK checksum)')
    p.add_argument('--version-code',type=int)
    p.add_argument('--version-name')
    p.add_argument('--baseline',type=Path)
    p.add_argument('--nondebuggable',action='store_true')
    p.add_argument('--same-signer',action='store_true')
    opts=p.parse_args()
    if opts.same_signer and not opts.baseline: p.error('--same-signer requires --baseline')
    release_options(opts)
    if opts.package is None: opts.package='app.tubio.debug'
    cert=signing_hash(opts.bt,opts.apk,opts.cert_sha256)
    print('Signer SHA-256:',cert)
    xml=subprocess.check_output([str(opts.bt/'aapt2'),'dump','xmltree',str(opts.apk),'--file','AndroidManifest.xml'],text=True)
    require(re.search(r'\bA: package="'+re.escape(opts.package)+r'"',xml),'Package mismatch')
    require(attr(xml,'minSdkVersion')=='26','Minimum API mismatch')
    dbg=attr(xml,'debuggable')
    print('Debuggable:',dbg,'targetSdk:',attr(xml,'targetSdkVersion'))
    if opts.nondebuggable or opts.release: require(dbg in ('false',None),'Expected non-debuggable APK')
    if opts.release:
        require(attr(xml,'versionCodeMajor') in (None,'0','0x0'),'Unsupported major version code')
        require(release_version(opts.bt,opts.apk,opts.package)==(opts.version_code,opts.version_name),
                'Release version code or name mismatch')
        print('Release identity:',opts.package,opts.version_code,opts.version_name)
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
        match=signing_hash(opts.bt,opts.baseline,opts.cert_sha256 if opts.same_signer else None)==cert
        print('Same signing certificate as baseline:',match)
        if opts.same_signer: require(match,'Cannot treat as an in-place upgrade with this signer')
        if opts.release and opts.same_signer:
            base_xml=subprocess.check_output([str(opts.bt/'aapt2'),'dump','xmltree',str(opts.baseline),'--file','AndroidManifest.xml'],text=True)
            require(attr(base_xml,'versionCodeMajor') in (None,'0','0x0'),'Unsupported baseline major version code')
            code,name=release_version(opts.bt,opts.baseline,opts.package)
            require(opts.version_code>code and opts.version_name!=name,
                    'Expected an increasing release code and a distinct version name')
    if opts.release:
        digest=hashlib.sha256()
        with opts.apk.open('rb') as apk:
            for chunk in iter(lambda:apk.read(1024*1024),b''): digest.update(chunk)
        print('APK SHA-256:',digest.hexdigest())
    print('APK checks passed; runtime and actual device update not tested.')
if __name__=='__main__': main()
