"""Build checked release archives. Requires Python 3.11+, Rust and JDK 25."""
import argparse
import hashlib
import io
import json
import os
from pathlib import Path
import platform
import plistlib
import shutil
import subprocess
import tarfile
import tempfile
import tomllib
import urllib.request
import zipfile

ROOT = Path(__file__).resolve().parents[1]
DIST = ROOT / "dist"
RELEASE = DIST / "release"
TARGETS = json.loads((ROOT / "bridge/targets.json").read_text())
VERSION = tomllib.loads((ROOT / "Cargo.toml").read_text())["package"]["version"]
LOADER = "0.20.1"
PMC = "5.0.6"
HASHES = {
    "macos-aarch64": "be8c181a0292bce7e61f3de25af1cc17c2a5b75d71b0b7c96af6342ca234037a",
    "macos-x86_64": "725fc01f85795882b1231ed0445d866250b4e5bb87f91410fda74562a334f183",
    "linux-x86_64-gnu": "9b55d0d75b4e5a30d697109869a301009c5927883d34746ce212605e8a61ecad",
    "windows-x86_64-msvc": "e693a0d05bbf87411ae5c0967e04c2f461ec2005cbbdf6536e4195ff3fafac89",
}
WINDOWS = platform.system() == "Windows"
MAC = platform.system() == "Darwin"
EXT = ".exe" if WINDOWS else ""


def run(*args):
    subprocess.run(args, check=True, cwd=ROOT)


def check_jar(jar, game):
    with zipfile.ZipFile(jar) as z:
        meta = json.loads(z.read("fabric.mod.json"))
        mixins = json.loads(z.read("asymptotic.mixins.json"))
        assert meta["id"] == "asymptotic" and meta["version"] == VERSION
        assert meta["depends"]["minecraft"] == game
        assert meta["depends"]["fabricloader"] == ">=" + LOADER
        assert meta["depends"]["java"] == ">=" + str(TARGETS[game]["java"])
        assert z.testzip() is None
        for hook in mixins["client"]:
            data = z.read(mixins["package"].replace(".", "/") + "/" + hook + ".class")
            assert int.from_bytes(data[6:8], "big") == 44 + TARGETS[game]["java"]
            if game.startswith("1."):
                assert b"net/minecraft/class_" in data, f"Unmapped jar for {game}"


def bridges():
    for game in TARGETS:
        run("bridge/gradlew.bat" if WINDOWS else "bridge/gradlew",
            "-p", "bridge", "-Pmc=" + game, "build")
        name = f"asymptotic-{game}-{VERSION}.jar"
        jar = ROOT / "bridge/build" / game / "libs" / name
        check_jar(jar, game)
        shutil.copy2(jar, RELEASE / name)
        prism = RELEASE / f"Asymptotic-Prism-{game}.zip"
        with zipfile.ZipFile(prism, "w", compression=zipfile.ZIP_DEFLATED) as z:
            z.writestr("instance.cfg", f"InstanceType=OneSix\nname=Asymptotic {game}\n")
            z.writestr("mmc-pack.json", json.dumps({"formatVersion": 1, "components": [
                {"uid": "net.minecraft", "version": game, "important": True},
                {"uid": "net.fabricmc.fabric-loader", "version": LOADER}
            ]}))
            z.write(jar, f".minecraft/mods/{name}")
            z.write(ROOT / "LICENSE", "LICENSE")
        with zipfile.ZipFile(prism) as z:
            assert z.testzip() is None
            assert z.read(f".minecraft/mods/{name}") == jar.read_bytes()


def engine(target, folder, resources):
    ext = ".zip" if WINDOWS else ".tar.gz"
    name = f"portablemc-{PMC}-{target}{ext}"
    url = f"https://github.com/theorzr/portablemc/releases/download/v{PMC}/{name}"
    with urllib.request.urlopen(url, timeout=90) as response:
        data = response.read()
    if hashlib.sha256(data).hexdigest() != HASHES[target]:
        raise ValueError("Unexpected PortableMC archive digest")
    # Extract only these two members. Never trust archive paths as output names.
    files = {"portablemc" + EXT: folder / ("portablemc" + EXT),
             "LICENSE": resources / "LICENSE-PortableMC"}
    if WINDOWS:
        with zipfile.ZipFile(io.BytesIO(data)) as z:
            for key, path in files.items():
                path.write_bytes(z.read(next(n for n in z.namelist() if Path(n).name == key)))
    else:
        with tarfile.open(fileobj=io.BytesIO(data), mode="r:gz") as z:
            for key, path in files.items():
                member = next(m for m in z.getmembers() if Path(m.name).name == key and m.isfile())
                path.write_bytes(z.extractfile(member).read())
    exe = folder / ("portablemc" + EXT)
    exe.chmod(0o755)
    run(exe, "--version")
    return exe


def desktop():
    arch = "aarch64" if platform.machine().lower() in ("aarch64", "arm64") else "x86_64"
    target = ("macos-" + arch if MAC else
              "windows-x86_64-msvc" if WINDOWS else "linux-x86_64-gnu")
    if not MAC and arch != "x86_64":
        raise ValueError("Use an x86-64 host for Windows and Linux builds")
    os.environ["CARGO_TARGET_DIR"] = str(ROOT / "target")
    run("cargo", "build", "--release", "--locked", "--bins")
    binary = ROOT / "target/release"
    with tempfile.TemporaryDirectory(dir=DIST) as tmp:
        stage = Path(tmp)
        app = stage / ("Asymptotic.app" if MAC else "Asymptotic")
        folder = app / "Contents/MacOS" if MAC else app
        resources = app / "Contents/Resources" if MAC else app
        folder.mkdir(parents=True)
        (resources / "bridges").mkdir(parents=True)
        for game in TARGETS:
            jar = RELEASE / f"asymptotic-{game}-{VERSION}.jar"
            check_jar(jar, game)
            shutil.copy2(jar, resources / "bridges" / (game + ".jar"))
        for exe in ["asymptotic", "survey"]:
            shutil.copy2(binary / (exe + EXT), folder)
        shutil.copy2(ROOT / "LICENSE", resources)
        runtime = engine(target, folder, resources)
        if MAC:
            icons = stage / "Asymptotic.iconset"
            icons.mkdir()
            run("cargo", "run", "--release", "--locked", "--example", "icons", "--", icons)
            run("iconutil", "-c", "icns", icons, "-o", resources / "Asymptotic.icns")
            info = dict(CFBundleExecutable="asymptotic", CFBundleIdentifier="dev.enscript.asymptotic",
                        CFBundleName="Asymptotic", CFBundleIconFile="Asymptotic.icns", CFBundlePackageType="APPL",
                        CFBundleVersion="2", CFBundleShortVersionString=VERSION, NSHighResolutionCapable=True)
            (app / "Contents/Info.plist").write_bytes(plistlib.dumps(info))
            for path in [runtime, folder / "survey", app]:
                run("codesign", "--force", "--sign", "-", path)
            run("codesign", "--verify", "--strict", "--deep", app)
            run("ditto", "-c", "-k", "--keepParent", app, RELEASE / f"Asymptotic-{target}.zip")
        elif WINDOWS:
            shutil.make_archive(str(RELEASE / "Asymptotic-windows-x86_64"), "zip", stage, app.name)
        else:
            shutil.make_archive(str(RELEASE / "Asymptotic-linux-x86_64"), "gztar", stage, app.name)
        # Only replace an earlier local build if it has our expected structure.
        dest = DIST / app.name
        if dest.exists():
            expected = dest / ("Contents/MacOS/asymptotic" if MAC else "asymptotic" + EXT)
            if not expected.is_file() or dest.is_symlink():
                raise ValueError(f"Move the existing folder first: {dest}")
            dest.rename(stage / "previous")
        app.rename(dest)
        shutil.copy2(binary / ("survey" + EXT), DIST)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("component", choices=["all","bridges","desktop"], default="all", nargs="?")
    args = parser.parse_args()
    RELEASE.mkdir(parents=True, exist_ok=True)
    if args.component != "desktop":
        bridges()
    if args.component != "bridges":
        desktop()
