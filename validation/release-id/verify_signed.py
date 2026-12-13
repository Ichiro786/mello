"""Extra private release gate. Run only on a trusted machine AFTER isolated signing."""
import argparse
from pathlib import Path
import re
import subprocess
import sys

APP = "io.github.ichiro786.selka"
CODE = "2484"
VERSION = "1.0.0-rc1"
AUTH = APP + ".search_provider"
NS = "com.liskovsoft.smartyoutubetv2.tv"

def check(cond, why):
    if not cond:
        raise SystemExit(why)

def validate(config, manifest, searchable, resources):
    # From an empty output dir; do not supply stub or preview BuildConfig.
    check("package "+NS+";" in config, "app code namespace changed")
    for field, value in {"APPLICATION_ID": '"'+APP+'"', "EXPRESSIVE_TV": "true",
                         "EXPRESSIVE_WATCH": "false", "BUILD_TYPE": '"release"'}.items():
        check(re.findall(r"\b"+field+r"\s*=\s*([^;\n]+);", config)==[value],
              "unexpected generated BuildConfig field: "+field)
    def attrs(doc, field):
        return re.findall(r'\bA: (?:android:)?'+field+r'(?:\(0x[\da-fA-F]+\))?="([^"]+)"', doc)
    authorities = attrs(manifest, "authorities")
    check(authorities.count(AUTH)==1 and authorities.count(APP+".androidx-startup")==1,
          "missing or ambiguous Selka provider")
    check(all(a.startswith(APP+".") and ";" not in a for a in authorities), "unexpected authority")
    check(APP+".ACCESS_VIDEO_DATA" in attrs(manifest,"name"), "missing app-scoped permission")
    check(attrs(searchable, "searchSuggestAuthority")==[AUTH] and
          attrs(searchable, "searchSuggestIntentData")==["content://"+AUTH+"/video"],
          "search routing does not match deployment")
    for key, val in {"search_authority":AUTH, "tubio_music_package_id":APP}.items():
        blocks = re.split(r"(?m)^\s*resource 0x[\da-fA-F]+\s+", resources)
        matches = [b for b in blocks if re.match(r"(?:[\w.]+:)?string/"+key+r"\b", b)]
        check(len(matches)==1 and re.findall(r'(?m)^\s*\([^)]*\)\s+"([^"]*)"',matches[0])==[val],
              "missing or ambiguous compiled package string: "+key)

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("apk", type=Path)
    for arg in ("bt", "guard", "build-config"):
        p.add_argument("--"+arg, type=Path, required=True)
    p.add_argument("--cert-sha256", required=True)
    p.add_argument("--baseline", type=Path)
    a=p.parse_args()
    check(re.fullmatch("[0-9a-fA-F]{64}",a.cert_sha256), "trusted SHA-256 certificate pin required")
    gate=[sys.executable, str(a.guard), str(a.apk), "--bt",str(a.bt), "--release",
          "--package",APP,"--version-code",CODE,"--version-name",VERSION,
          "--cert-sha256",a.cert_sha256]
    if a.baseline:
        gate.extend(["--baseline",str(a.baseline),"--same-signer"])
    report=subprocess.check_output(gate,text=True)
    check("APK checks passed" in report and "Release identity: "+APP+" "+CODE+" "+VERSION in report,
          "missing signed identity evidence")
    def dump(kind,*args):
        return subprocess.check_output([str(a.bt/"aapt2"),"dump",kind,str(a.apk),*args],text=True)
    validate(a.build_config.read_text(), dump("xmltree","--file","AndroidManifest.xml"),
             dump("xmltree","--file","res/xml/searchable.xml"), dump("resources"))
    print(report, end="")
    print("Static package routing verified. Co-install, search, upgrade and playback still require device tests.")
if __name__=="__main__":
    main()
