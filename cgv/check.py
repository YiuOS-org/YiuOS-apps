#!/usr/bin/env python3
"""Do our patches, build settings and switches still fit a version of Chromium?

  check.py             the version in VERSION
  check.py --latest    the newest stable version for Android; says if it differs
  check.py 160.0.1.2   any version

Fetches only the few files it needs, so it takes seconds. It cannot say that Chromium also builds.
"""
import concurrent.futures, json, pathlib, re, subprocess, sys, tempfile, urllib.error, urllib.request

HERE = pathlib.Path(__file__).resolve().parent
RAW = "https://raw.githubusercontent.com/chromium/chromium/{}/{}"
STABLE = "https://chromiumdash.appspot.com/fetch_releases?channel=Stable&platform=Android&num=1"
GN = ["components/variations/service/BUILD.gn", "google_apis/BUILD.gn", "google_apis/config.gni", "net/features.gni",
      "third_party/widevine/cdm/widevine.gni", "device/vr/buildflags/buildflags.gni", "remoting/remoting_enable.gni",
      "build/config/features.gni", "media/media_options.gni", "build/config/android/config.gni",
      "build/config/compiler/compiler.gni", "build/config/compiler/pgo/pgo.gni", "build/toolchain/gcc_toolchain.gni",
      "third_party/blink/renderer/config.gni", "third_party/ffmpeg/ffmpeg_options.gni"]
KNOWN = {"target_os", "target_cpu", "is_debug", "is_official_build", "is_component_build",  # GN's own or BUILDCONFIG's
         "ffmpeg_branding"}  # lives in a repository of its own


def fetch(url):
    for turn in range(3):
        try:
            return urllib.request.urlopen(url, timeout=60).read()
        except urllib.error.HTTPError as e:
            if e.code == 404:
                return None
            if turn == 2:
                raise
        except OSError:
            if turn == 2:
                raise


def switches():
    lines = (HERE / "switches.txt").read_text().splitlines()
    return [l.split() for l in lines if l.strip() and not l.startswith("#")]


def main():
    ours = (HERE / "VERSION").read_text().strip()
    arg = sys.argv[1] if len(sys.argv) > 1 else ours
    version = json.loads(fetch(STABLE))[0]["version"] if arg == "--latest" else arg
    print(f"Chromium {version}" + ("" if version == ours else f" (ours is {ours})"))

    patches = sorted((HERE / "patches").glob("*.patch"))
    need = {f for p in patches for f in re.findall(r"^--- a/(\S+)", p.read_text(errors="replace"), re.M)}
    need |= {s[2] for s in switches()} | set(GN)
    wrong = []
    with tempfile.TemporaryDirectory() as tmp:
        tree = pathlib.Path(tmp)
        with concurrent.futures.ThreadPoolExecutor(24) as pool:
            for name, data in zip(sorted(need), pool.map(lambda f: fetch(RAW.format(version, f)), sorted(need))):
                if data is None:
                    continue  # a missing file shows up below as a patch or a switch that does not fit
                (tree / name).parent.mkdir(parents=True, exist_ok=True)
                (tree / name).write_bytes(data)
        if not any(tree.iterdir()):
            sys.exit("There is no such version.")
        subprocess.run(["git", "init", "-q"], cwd=tree, check=True)
        for kind, name, file in switches():
            text = (tree / file).read_text(errors="replace") if (tree / file).exists() else ""
            if not re.search(rf'"{re.escape(name)}"|BASE_FEATURE\(\s*k{re.escape(name)}\b', text):
                wrong.append(f"switch {name} is gone from {file}")
        gn = "\n".join((tree / f).read_text() for f in GN if (tree / f).exists())
        for name in re.findall(r"^(\w+) =", (HERE / "args.gn").read_text(), re.M):
            if name not in KNOWN and not re.search(rf"^\s+{name} =", gn, re.M):
                wrong.append(f"build setting {name} was not found")
        for p in patches:
            r = subprocess.run(["git", "apply", "--whitespace=nowarn", str(p)], cwd=tree, capture_output=True, text=True)
            if r.returncode:
                wrong.append(f"patch {p.name} does not fit:\n    " + r.stderr.strip().replace("\n", "\n    "))
    print("\n".join(wrong) or f"All {len(patches)} patches, {len(switches())} switches and the build settings fit.")
    sys.exit(bool(wrong))


if __name__ == "__main__":
    main()
