"""Build the embedded Android runtime from versioned Maven Central artifacts."""
import hashlib
import io
import json
import os
from pathlib import Path
import urllib.request
import zipfile

VERSION = "16.1.0"
TARGET = "3.11.10-1"
ABIS = ("arm64-v8a", "x86_64", "armeabi-v7a", "x86")
BASE = "https://repo.maven.apache.org/maven2/com/chaquo/python/"


def artifact(path):
    cache = Path(os.environ["WINNER_MAVEN_CACHE"])
    cache.mkdir(parents=True, exist_ok=True)
    target = cache / Path(path).name
    checksum = target.with_suffix(target.suffix + ".sha256")
    if not checksum.exists():
        checksum.write_bytes(urllib.request.urlopen(BASE + path + ".sha256", timeout=30).read())
    if not target.exists():
        data = urllib.request.urlopen(BASE + path, timeout=60).read()
        if hashlib.sha256(data).hexdigest() != checksum.read_text().strip():
            raise ValueError(path)
        target.write_bytes(data)
    if hashlib.sha256(target.read_bytes()).hexdigest() != checksum.read_text().strip():
        raise ValueError(path)
    return target


def runtime(name, suffix):
    return artifact(f"runtime/{name}/{VERSION}/{name}-{VERSION}{suffix}")


def archive(files):
    out = io.BytesIO()
    with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as zipped:
        for name, content in files.items():
            zipped.writestr(name, content)
    return out.getvalue()


def bundle(apk, root):
    import certifi
    assets = {
        "bootstrap.imy": runtime("bootstrap", "-3.11.imy").read_bytes(),
        "stdlib-common.imy": artifact(f"target/{TARGET}/target-{TARGET}-stdlib.zip").read_bytes(),
        "cacert.pem": Path(certifi.where()).read_bytes(),
        "requirements.imy": archive({}),
        "app.imy": archive({"phone_engine.py": (root / "scripts/phone_engine.py").read_bytes()}),
    }
    for abi in ABIS:
        with zipfile.ZipFile(artifact(f"target/{TARGET}/target-{TARGET}-{abi}.zip")) as target:
            for name in target.namelist():
                if not name.endswith(".so"):
                    continue
                if name.startswith("jniLibs/"):
                    apk.writestr("lib/" + name[8:], target.read(name))
                elif name.startswith("lib-dynload/"):
                    assets[f"bootstrap-native/{abi}/{Path(name).name}"] = target.read(name)
        apk.writestr(f"lib/{abi}/libchaquopy_java.so", runtime("libchaquopy_java", f"-3.11-{abi}.so").read_bytes())
        assets[f"bootstrap-native/{abi}/java/chaquopy.so"] = runtime("chaquopy", f"-3.11-{abi}.so").read_bytes()
        assets[f"stdlib-{abi}.imy"] = archive({})
    manifest = {"python_version": "3.11", "extract_packages": [],
                "assets": {k: hashlib.sha256(v).hexdigest() for k, v in assets.items()}}
    assets["build.json"] = json.dumps(manifest).encode()
    for name, value in assets.items():
        apk.writestr("assets/chaquopy/" + name, value, zipfile.ZIP_STORED if name.endswith(".imy") else zipfile.ZIP_DEFLATED)
    app = root.parent / "winner_agent_mvp"
    files = {}
    # Do not sweep local backups, experimental code or new assets into the APK.
    for relative in json.loads((root/"scripts/club-files.json").read_text(encoding="utf-8")):
        path = (app / relative).resolve()
        if not path.is_relative_to(app.resolve()):
            raise ValueError("Unexpected bundle path")
        files[relative] = path.read_bytes()
    page = files["v2.0/index.html"].decode()
    page = page.replace("<head>", """<head><meta http-equiv="Content-Security-Policy" content="default-src 'self'; script-src 'self' 'unsafe-inline'; style-src 'self' 'unsafe-inline'; img-src 'self' data: blob:; connect-src 'none'; frame-src 'none'; object-src 'none'; form-action 'none'; base-uri 'none'"><script src="/club.js"></script>""")
    page = page.replace("</head>", '<link rel="stylesheet" href="/club.css"></head>')
    files["v2.0/index.html"] = page.encode()
    for name in ["club.js","club.css"]:
        files["v2.0/" + name] = (root / "scripts" / name).read_bytes()
    files["v2.0/club.js"] += bytes([10]) + (root / "scripts" / "workflow.js").read_bytes()
    files["config/settings.json"] = b'{"version":"V2.2","ai_service":{"api_key":""}}'
    apk.writestr("assets/club.zip", archive(files))


if __name__ == "__main__":
    runtime("chaquopy_java", ".jar")
    runtime("bootstrap", "-3.11.imy")
    artifact(f"target/{TARGET}/target-{TARGET}-stdlib.zip")
    for abi in ABIS:
        artifact(f"target/{TARGET}/target-{TARGET}-{abi}.zip")
        runtime("libchaquopy_java", f"-3.11-{abi}.so")
        runtime("chaquopy", f"-3.11-{abi}.so")
        print(abi, flush=True)
