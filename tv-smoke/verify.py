"""Local, offline deterministic checks. No assembly, AVD launch, repository changes or network."""
import contextlib
import io
from pathlib import Path
import subprocess
import sys
from zipfile import ZipFile
from fixture import APP, DEVICE, IMAGE, apk_check, elf, image_check, require, stage

lane = Path(__file__).resolve().parent
src = Path(sys.argv[1]).resolve() if len(sys.argv) > 1 else lane.parents[2] / 'src'
files = [src / rel for rel in ('smarttubetv/build.gradle', 'music/app/build.gradle.kts',
                                'smarttubetv/src/main/AndroidManifest.xml')]


def rejects(fn, *args):
    try:
        fn(*args)
    except ValueError:
        return
    raise AssertionError(f"Expected rejection by {fn.__name__}")


def libs_jar(arch, header):
    z = io.BytesIO()
    with ZipFile(z, 'w') as jar:
        for name in ('libj2v8.so', 'libconvx_analysis.so'):
            jar.writestr('lib/' + arch + '/' + name, header)
    return z


subprocess.run(['bash', '-n', lane / 'ci.sh'], check=True)
originals = [f.read_text() for f in files]
gradle, music, manifest = stage(*originals)
require("abiFilters.addAll(['x86'])" in gradle and 'enable false' in gradle and
        'universalApk false' in gradle and 'ndk.abiFilters += "x86"' in music and
        'android.permission.INTERNET" tools:node="remove"' in manifest, "Staging output")
rejects(stage, gradle, music, manifest)
rejects(stage, *originals[:2], originals[2] * 2)
require(all(f.read_text() == before for f, before in zip(files, originals)), 'Unexpected write')
print('PASS: guarded substitutions in memory, reject modified and duplicate inputs')
candidate = f'  {IMAGE} | 1 | test listing'
require(image_check(candidate, DEVICE) == IMAGE, 'image validation')
for bad in (IMAGE + '_64', IMAGE.replace('android-tv', 'google_apis'), '', IMAGE.replace('28', '27')):
    rejects(image_check, bad + ' | test', DEVICE)
rejects(image_check, candidate, 'pixel_6')
print('PASS: synthetic package list requires exact TV API/ABI and profile')
jni = src / 'SharedModules/j2v8/src/main/jniLibs'
x86 = (jni / 'x86/libj2v8.so').read_bytes()[:52]
arm = (jni / 'armeabi-v7a/libj2v8.so').read_bytes()[:52]
elf(x86)
for wrong in (arm, (jni / 'x86_64/libj2v8.so').read_bytes()[:52], x86[:12]):
    rejects(elf, wrong)
print('PASS: actual upstream J2V8 headers accept x86, reject ARM/x64/truncated')
data = f"""package: name='{APP}' versionName='1.0.6-selka-preview'
minSdkVersion:'26'
application-debuggable
leanback-launchable-activity
"""
with contextlib.redirect_stdout(io.StringIO()):
    apk_check(libs_jar('x86', x86), data)
    apk_check(libs_jar('x86', x86), data.replace(APP, APP+'.test'), True)
for bad in (data.replace(APP, 'other'), data.replace('26','30'), data+'android.permission.INTERNET',
            data.replace('application-debuggable', ''), data.replace('-selka-preview', '-selka-perf-preview')):
    rejects(apk_check, libs_jar('x86', x86), bad)
rejects(apk_check, libs_jar('armeabi-v7a', arm), data)
rejects(apk_check, libs_jar('x86', arm), data)
print('PASS: synthetic APK guards reject Internet permission, foreign package, wrong build, bad ABI')
