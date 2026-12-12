"""Fail-closed CI fixture guards. No live edits outside the disposable CI checkout."""
from pathlib import Path
import os
import re
import sys
import zipfile

IMAGE = "system-images;android-28;android-tv;x86"
DEVICE = "tv_1080p"
APP = "app.tubio.debug"


def require(ok, reason):
    if not ok:
        raise ValueError(reason)


def image_check(packages, devices):
    ids = {line.partition("|")[0].strip() for line in packages.splitlines() if "|" in line}
    require(IMAGE in ids, f"No exact stable SDK package {IMAGE}; no fallback to phone/ARM/x86_64")
    require(DEVICE in devices.split(), f"TV hardware profile {DEVICE} unavailable")
    return IMAGE


def once(text, old, new):
    require(text.count(old) == 1, f"Unexpected staging input: {old}")
    return text.replace(old, new)


def stage(gradle, music, manifest):
    # No armv7 build flag or misleading output name. TV upstream explicitly lists x86.
    gradle = once(gradle, "abiFilters.addAll(armv7Only ? ['armeabi-v7a'] : ['armeabi-v7a', 'arm64-v8a', 'x86'])",
                  "abiFilters.addAll(['x86'])")
    gradle = once(gradle, "enable !armv7Only", "enable false")
    gradle = once(gradle, "universalApk !armv7Only", "universalApk false")
    gradle = once(gradle, '(armv7Only ? "armeabi-v7a" : "universal")', '"x86-guest-only"')
    music = once(music, 'if (providers.gradleProperty("tubioArmv7").orNull == "true") {\n'
                        '            ndk.abiFilters += "armeabi-v7a"\n        }', 'ndk.abiFilters += "x86"')
    manifest = once(manifest, '<uses-permission android:name="android.permission.INTERNET" />',
                    '<uses-permission android:name="android.permission.INTERNET" tools:node="remove" />')
    return gradle, music, manifest


def elf(data):
    require(len(data) >= 52 and data[:6] == b"\x7fELF\x01\x01" and data[16:20] == b"\x03\x00\x03\x00",
            "Expected little-endian ET_DYN ELF32 / EM_386")


def apk_check(apk, badging, test=False):
    expected = APP + (".test" if test else "")
    require(badging.startswith("package: name='" + expected + "' "), f"Wrong package: {expected} required")
    require("android.permission.INTERNET" not in badging, "Fixture must not have Internet permission")
    if not test:
        require("application-debuggable" in badging and "-selka-preview'" in badging, "Wrong variant")
        require("leanback-launchable-activity" in badging, "No TV launch alias")
        require(re.search(r"^(?:minSdkVersion|sdkVersion):'26'$", badging, re.M), "Review changed minSdk")
    with zipfile.ZipFile(apk) as z:
        libs = [n for n in z.namelist() if n.startswith("lib/") and n.endswith(".so")]
        if not test:
            require("lib/x86/libj2v8.so" in libs and "lib/x86/libconvx_analysis.so" in libs,
                    "Required native libraries absent")
        for n in libs:
            require(re.fullmatch(r"lib/x86/[^/]+\.so", n), "Foreign ABI: " + n)
            with z.open(n) as stream:
                elf(stream.read(52))
        print(expected, *sorted(libs), sep="\n")


if __name__ == "__main__":
    command, *args = sys.argv[1:]
    if command == "image":
        print(image_check(*(Path(p).read_text() for p in args)))
    elif command == "stage":
        require(os.environ.get("GITHUB_ACTIONS") == "true" and os.environ.get("RUNNER_ENVIRONMENT") == "github-hosted"
                and Path.cwd() == Path(os.environ["GITHUB_WORKSPACE"]) / "tubio", "CI checkout only")
        paths = [Path("smarttubetv/build.gradle"), Path("music/app/build.gradle.kts"),
                 Path("smarttubetv/src/main/AndroidManifest.xml")]
        staged = stage(*(p.read_text() for p in paths))
        for path, body in zip(paths, staged):
            require(not path.is_symlink() and path.resolve().is_relative_to(Path.cwd()), "Invalid checkout")
            path.write_text(body)
    elif command in ("app", "test"):
        apk_check(args[0], Path(args[1]).read_text(), command == "test")
    else:
        sys.exit("Expected image, stage, app or test")
