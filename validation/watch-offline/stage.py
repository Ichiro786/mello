"""Create a NEW throwaway androidTest overlay; never alter the reference fixture or app."""
from hashlib import sha256
from pathlib import Path
import sys

here = Path(__file__).resolve().parent
lane, dest = map(Path, sys.argv[1:])

def pinned(path, expected):
    data = path.read_bytes()
    if sha256(data).hexdigest() != expected:
        raise ValueError("Review changed fixture before staging: " + path.name)
    return data

def change(src, old, new):
    if src.count(old) != 1:
        raise ValueError("Ambiguous test entry point")
    return src.replace(old, new)

smoke = pinned(lane / 'TvGuestSmoke.java', '69bed0288ace6d211835536db0e22b84c43d76c4234519e486cf848c1d743067').decode()
attach = pinned(lane / 'TvWatchAttachment.java', 'ddbab838fcd9885bd2813a495330b98cc29502f2bb6196caeb7e51d1de8fe6fd').decode()
runner = pinned(lane / 'TvGuestInstrumentedTest.java', '3900aaf25e82fae7d6528ff61cdf7d88d763bd5cada16f7a391de6c6a8bf35b1')
media = pinned(here / 'selka-offline.mp4', '501ca507ec42bf73465ef236528a9d622c791d441dfd0877684535b74ca06ca9')
smoke = change(smoke, 'new TvWatchAttachment(inst).run();',
               'new TvWatchAttachment(inst).run(label -> sees(label, false));')
attach = change(attach, 'void run() {', 'void run(java.util.function.Predicate<String> visible) {')
attach = change(attach, 'await(monitor, initial);', 'Host restored = await(monitor, initial);')
needle = 'Log.i("SelkaSmoke", "PASS Watch layer replaced after Activity recreation");'
attach = change(attach, needle, needle + '\n            new TvWatchClip(inst, restored.activity, visible).run();')
dest.mkdir(exist_ok=False)
src = dest / 'java/app/tubio/expressive'
src.mkdir(parents=True)
(src / 'TvGuestSmoke.java').write_text(smoke)
(src / 'TvWatchAttachment.java').write_text(attach)
(src / 'TvGuestInstrumentedTest.java').write_bytes(runner)
(src / 'TvWatchClip.java').write_bytes((here / 'TvWatchClip.java').read_bytes())
(dest / 'assets').mkdir()
(dest / 'assets/selka-offline.mp4').write_bytes(media)
