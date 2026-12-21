"""Verify all platform builds against the downloads page and write SHA256SUMS."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import tarfile
import zipfile

from package import LOADER, ROOT, TARGETS, VERSION, check_jar


def desktop(path, jars):
    mac = "-macos-" in path.name
    windows = "-windows-" in path.name
    folder = "Asymptotic.app/Contents/MacOS/" if mac else "Asymptotic/"
    resources = "Asymptotic.app/Contents/Resources/" if mac else folder

    def check(read, mode):
        for name in ("asymptotic", "portablemc", "survey"):
            binary = folder + name + (".exe" if windows else "")
            assert read(binary), f"Empty {binary} in {path}"
            assert windows or mode(binary) & 0o111, f"Missing executable bit for {binary}"
        assert read(resources + "LICENSE") and read(resources + "LICENSE-PortableMC")
        for game, jar in jars.items():
            assert read(resources + f"bridges/{game}.jar") == jar, f"{path} disagrees on {game}"

    if path.suffix == ".gz":
        with tarfile.open(path, "r:gz") as archive:
            check(lambda name: archive.extractfile(name).read(),
                  lambda name: archive.getmember(name).mode)
    else:
        with zipfile.ZipFile(path) as archive:
            assert archive.testzip() is None, path
            check(archive.read, lambda name: archive.getinfo(name).external_attr >> 16)


def verify(folder):
    if not __debug__:
        raise RuntimeError("Run without Python optimization to enable all checks")
    files = []
    jars = {}
    for game in TARGETS:
        jar = folder / f"asymptotic-{game}-{VERSION}.jar"
        check_jar(jar, game)
        jars[game] = jar.read_bytes()
        prism = folder / f"Asymptotic-Prism-{game}.zip"
        with zipfile.ZipFile(prism) as archive:
            assert archive.testzip() is None, prism
            assert b"InstanceType=OneSix" in archive.read("instance.cfg")
            components = json.loads(archive.read("mmc-pack.json"))["components"]
            assert {c["uid"]: c["version"] for c in components} == {
                "net.minecraft": game, "net.fabricmc.fabric-loader": LOADER
            }, prism
            assert archive.read(".minecraft/mods/" + jar.name) == jars[game], prism
        files.extend([jar, prism])

    for suffix in ("linux-x86_64.tar.gz", "macos-aarch64.zip", "macos-x86_64.zip", "windows-x86_64.zip"):
        path = folder / ("Asymptotic-" + suffix)
        desktop(path, jars)
        files.append(path)

    base = f"https://github.com/EnscriptDev/Asymptotic/releases/download/v{VERSION}/"
    page = (ROOT / "docs/downloads.html").read_text(encoding="utf-8")
    links = re.findall(r'href="([^"]+/releases/download/[^"]+)"', page)
    sums = folder / "SHA256SUMS"
    expected = [base + f.name for f in files + [sums]]
    assert sorted(links) == sorted(expected), "Check download links and release version"
    assert set(folder.iterdir()) - {sums} == set(files), "Unexpected files in release folder"
    sums.write_bytes("".join(
        f"{hashlib.sha256(f.read_bytes()).hexdigest()}  {f.name}\n" for f in sorted(files)
    ).encode("ascii"))
    print(f"Verified {len(files)} archives and {len(links)} links. Wrote {sums}.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("folder", type=Path, help="Directory of combined Bundles artifacts")
    verify(parser.parse_args().folder)
