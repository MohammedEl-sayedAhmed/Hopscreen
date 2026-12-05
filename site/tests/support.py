"""Made-up files for the website's tests (site/tests/test_site.py): the latest release as GitHub's API gives it, with
its SHA256SUMS.txt, and stand-ins for the owner's logo files (a plain made-up shape, never a real logo). Nothing here
is real, and nothing is fetched.
"""
import json
from pathlib import Path

REPO = "https://github.com/MohammedEl-sayedAhmed/Hopscreen"
TAG = "v0.1.0"
APK = "Hopscreen-0.1.0.apk"
SIZE = 7340032  # 7.0 MB, to the byte
SHA = "d4e1374575e5b9c9c9f6cc727ee51e753646526cd4975318289bb8258a31291c"
OTHER_SHA = "663b79805b8c17d1243d30af02497b02a8c716650145966732fbe1c986f7f2a7"
SUMS = f"{SHA}  {APK}\n"


def release_json(tag=TAG, digest=True, **extra):
    """release.json for the release with tag, its APK with GitHub's digest when digest is True, plus a checksum
    list that is not the app."""
    apk = {"name": APK, "size": SIZE, "browser_download_url": f"{REPO}/releases/download/{tag}/{APK}"}
    if digest:
        apk["digest"] = f"sha256:{SHA}"
    sums = {"name": "SHA256SUMS.txt", "size": len(SUMS), "id": 4242,
            "browser_download_url": f"{REPO}/releases/download/{tag}/SHA256SUMS.txt"}
    return {"tag_name": tag, "prerelease": False, "draft": False, "assets": [apk, sums], **extra}


def write_release(folder, data=None, sums=None):
    """release.json (and SHA256SUMS.txt, when sums is given) in folder; returns the folder."""
    folder = Path(folder)
    folder.mkdir(parents=True, exist_ok=True)
    (folder / "release.json").write_text(json.dumps(data or release_json()), encoding="utf-8")
    if sums is not None:
        (folder / "SHA256SUMS.txt").write_text(sums, encoding="utf-8")
    return folder


def write_logos(folder, files):
    """Made-up logo files in folder, each a name from files: an SVG with a viewBox (a plain rounded box), or a PNG
    of one pixel. Returns the folder."""
    folder = Path(folder)
    folder.mkdir(parents=True, exist_ok=True)
    for name, size in files.items():
        if name.endswith(".svg"):
            width, height = size
            (folder / name).write_text(
                f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {width} {height}"><rect width="{width}" height="{height}" rx="8"/></svg>\n',
                encoding="utf-8")
        else:
            import struct
            import zlib

            def chunk(kind, data):
                body = kind + data
                return struct.pack(">I", len(data)) + body + struct.pack(">I", zlib.crc32(body))

            width, height = size
            raw = b"".join(b"\x00" + b"\x80\x80\x80" * width for _ in range(height))
            (folder / name).write_bytes(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", width, height, 8, 2, 0, 0, 0))
                                        + chunk(b"IDAT", zlib.compress(raw)) + chunk(b"IEND", b""))
    return folder
