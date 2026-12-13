"""Offline CLI contract tests with synthetic SDK output, not APK runtime tests."""
import contextlib
import importlib.util
import io
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
import zipfile

spec=importlib.util.spec_from_file_location("guard",Path(__file__).with_name("guard-apk.py"))
guard=importlib.util.module_from_spec(spec)
spec.loader.exec_module(guard)

PIN="ab"*32
PKG="io.example.selka.tv"
SIGN=f"""Verified using v2 scheme (APK Signature Scheme v2): true
Number of signers: 1
Signer #1 certificate DN: C=IN, O=Example, CN=Example Release
Signer #1 certificate SHA-256 digest: {PIN}
"""
BADGE=f"package: name='{PKG}' versionCode='7' versionName='0.7.0' compileSdkVersion='37'\n"
XML=f'''E: manifest (line=1)
  A: package="{PKG}"
  E: uses-sdk (line=2)
    A: android:minSdkVersion(0x0101020c)=26
  E: application (line=3)
    A: android:debuggable(0x0101000f)=false
'''
for alias,enabled in (('SelkaLauncher','true'),('YoutubeStyleLauncher','false')):
    XML+=f'''    E: activity-alias (line=4)
      A: android:name(0x01010003)="app.tubio.expressive.{alias}"
      A: android:enabled(0x0101000e)={enabled}
      A: android:exported(0x01010010)=true
      A: android:targetActivity(0x01010202)="com.example.ui.main.SplashActivity"
      E: intent-filter (line=5)
        E: action (line=6)
          A: android:name(0x01010003)="android.intent.action.MAIN"
        E: category (line=7)
          A: android:name(0x01010003)="android.intent.category.LEANBACK_LAUNCHER"
'''
ARGS=['--release','--package',PKG,'--version-code','7','--version-name','0.7.0','--cert-sha256',PIN.upper()]

class GuardTest(unittest.TestCase):
    def setUp(self):
        tmp=tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.apk=Path(tmp.name)/'new.apk'
        self.old=Path(tmp.name)/'old.apk'
        self.make_apk(self.apk)
        self.make_apk(self.old)
    @staticmethod
    def make_apk(file,abi='armeabi-v7a',machine=40):
        with zipfile.ZipFile(file,'w') as z:
            z.writestr(f'lib/{abi}/libsample.so',b'\x7fELF\x01\x01'+bytes(12)+machine.to_bytes(2,'little'))
    def invoke(self,args=ARGS,sign=SIGN,badge=BADGE,xml=XML,prev=None,prevsign=None):
        def sdk(cmd,text):
            self.assertTrue(text)
            if cmd[0]=='sdk/apksigner':
                self.assertEqual(cmd[1:4],['verify','--verbose','--print-certs'])
                return prevsign if prevsign and cmd[-1]==str(self.old) else sign
            self.assertEqual(cmd[0:2],['sdk/aapt2','dump'])
            if cmd[2]=='xmltree': return xml
            self.assertEqual(cmd[2],'badging')
            return prev if prev and cmd[-1]==str(self.old) else badge
        out=io.StringIO()
        with patch('sys.argv',['guard-apk.py',str(self.apk),'--bt','sdk']+args), \
             patch.object(guard.subprocess,'check_output',side_effect=sdk),contextlib.redirect_stdout(out):
            guard.main()
        return out.getvalue()
    def test_release_valid(self):
        self.assertIn('APK SHA-256:',self.invoke())
    def test_preview_unchanged(self):
        self.assertIn('APK checks passed',self.invoke(['--nondebuggable'],sign=SIGN.replace('Example Release','Android Debug'),xml=XML.replace(PKG,'app.tubio.debug')))
    def test_release_parameters(self):
        for n in (1,3,5,7):
            with self.subTest(n=n),self.assertRaises(SystemExit):
                self.invoke(ARGS[:n]+ARGS[n+2:])
        for key,bad in [(0,None),(2,'app.tubio.debug'),(2,'app.tubio'),(2,'app.selka.preview'),(2,'com.example.other'),(4,'0'),(6,'1-preview'),(8,'ab')]:
            args=list(ARGS)
            if bad is None: args.pop(key)
            else: args[key]=bad
            with self.subTest(key=key,bad=bad),self.assertRaises(SystemExit):
                self.invoke(args)
    def test_signing_rejections(self):
        for sign in [SIGN.replace('Example Release','Android Debug'),SIGN.replace('Example Release','AnDrOiD  deBug'),
                     SIGN.replace(PIN,'89'*32),SIGN.replace('signers: 1','signers: 2'),SIGN.replace('v2): true','v2): false'),
                     SIGN+f'Signer #2 certificate SHA-256 digest: {PIN}\n',SIGN.replace('certificate DN','missing DN'),SIGN.replace('#1 certificate SHA','#2 certificate SHA')]:
            with self.subTest(sign=sign),self.assertRaises(SystemExit): self.invoke(sign=sign)
        for pin in guard.PREVIEW_CERTS:
            with self.subTest(pin=pin),self.assertRaises(SystemExit):
                self.invoke(ARGS[:-1]+[pin],sign=SIGN.replace(PIN,pin))
    def test_version_rejections(self):
        for badge in [BADGE.replace(PKG,'app.tubio'),BADGE.replace("'7'","'8'"),BADGE.replace('0.7.0','0.6.0'),
                      BADGE+BADGE,BADGE+'application-debuggable\n','']:
            with self.subTest(badge=badge),self.assertRaises(SystemExit): self.invoke(badge=badge)
    def test_manifest_rejections(self):
        for xml in [XML.replace(PKG,'app.tubio'),XML.replace('=false','=true',1),XML.replace('=26','=25'),
                    XML.replace('LEANBACK_LAUNCHER','LAUNCHER'),XML.replace('YoutubeStyleLauncher','Other'),
                    XML+'  A: android:versionCodeMajor(0x01010576)=1\n']:
            with self.subTest(xml=xml),self.assertRaises(SystemExit): self.invoke(xml=xml)
    def test_native_rejections(self):
        for abi,machine in [('x86',3),('armeabi-v7a',183)]:
            self.make_apk(self.apk,abi,machine)
            with self.subTest(abi=abi),self.assertRaises(SystemExit): self.invoke()
    def test_same_signer_upgrade(self):
        args=ARGS+['--baseline',str(self.old),'--same-signer']
        old=BADGE.replace("'7'","'6'").replace('0.7.0','0.6.0')
        self.assertIn('APK checks passed',self.invoke(args,prev=old))
        for prev in [BADGE,old.replace(PKG,'app.tubio'),old.replace("'6'","'8'"),old.replace('0.6.0','0.7.0')]:
            with self.subTest(prev=prev),self.assertRaises(SystemExit): self.invoke(args,prev=prev)
        with self.assertRaises(SystemExit): self.invoke(args,prev=old,prevsign=SIGN.replace(PIN,'cd'*32))

if __name__=='__main__': unittest.main()
