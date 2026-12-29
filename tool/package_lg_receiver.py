#!/usr/bin/env python3
# SPDX-License-Identifier: AGPL-3.0-only
"""Builds assets/tv/lg-receiver.ipk, the LG TV app the phone installs, from lg_tv/ and samsung_tv/ (receiver.js, app.js).

    python tool/package_lg_receiver.py            # needs LG's packager: npm install -g @webos-tools/cli
    python tool/package_lg_receiver.py --check    # is the bundled package this very source? (no packager needed)

LG's own packager (ares-package) makes the package. Then every time stamp is moved to 2010 with the code below, taken
from CouchSubs scripts/normalize-ipk.py (commit 556cb4d): webOS opens a package with GNU tar and counts its warnings as
errors, so a TV whose clock is behind refuses files "from the future" ("ipk verified failed", -5). It also makes two
builds of the same source the same bytes, except for the packager's own version line.
"""
import gzip
import io
import json
import os
import re
import shutil
import subprocess
import sys
import tarfile
import tempfile

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
TARGET = os.path.join(ROOT, "assets", "tv", "lg-receiver.ipk")
# In the package: from here. Tests and package.json stay out.
FILES = {name: os.path.join("lg_tv", name) for name in (
    "appinfo.json", "index.html", "viewport.js", "style.css", "platform.js", "icon.png", "largeIcon.png")}
FILES.update({name: os.path.join("samsung_tv", name) for name in ("receiver.js", "app.js")})  # Shared with Samsung.
TEXT = (".js", ".json", ".html", ".css")

BASE = 1262304000  # 2010-01-01T00:00:00Z
AR_MAGIC = b"!<arch>\n"


def stamp(version):
    """0.9.113 → 2010-01-01 + 9113 dakika. Sayı okunamazsa taban."""
    parts = [int(p) for p in re.findall(r"\d+", version or "")[:3]]
    parts += [0] * (3 - len(parts))
    return BASE + (parts[0] * 100_000 + parts[1] * 1_000 + parts[2]) * 60


def read_ar(data):
    if not data.startswith(AR_MAGIC):
        raise ValueError("ar arşivi değil")
    members, offset = [], len(AR_MAGIC)
    while offset < len(data):
        header = data[offset:offset + 60]
        if len(header) < 60 or header[58:60] != b"`\n":
            raise ValueError("bozuk ar başlığı")
        size = int(header[48:58].strip())
        body = data[offset + 60:offset + 60 + size]
        if len(body) != size:
            raise ValueError("ar üyesi eksik")
        members.append((header, body))
        offset += 60 + size + (size & 1)
    return members


def write_ar(members, mtime):
    out = bytearray(AR_MAGIC)
    for header, body in members:
        header = bytearray(header)
        header[16:28] = str(mtime).encode().ljust(12)
        header[48:58] = str(len(body)).encode().ljust(10)
        out += header + body
        if len(body) & 1:
            out += b"\n"
    return bytes(out)


def fix_tar(raw, mtime):
    """Her ustar başlığının mtime alanını yazar ve sağlamasını yeniler."""
    raw = bytearray(raw)
    offset = 0
    while offset + 512 <= len(raw):
        header = raw[offset:offset + 512]
        if header == bytes(512):
            break
        if header[257:262] != b"ustar":
            raise ValueError("ustar başlığı değil")
        size_field = bytes(header[124:136]).strip(b"\0 ")
        size = int(size_field or b"0", 8)
        header[136:148] = b"%011o\0" % mtime
        header[148:156] = b" " * 8
        header[148:156] = b"%06o\0 " % sum(header)
        raw[offset:offset + 512] = header
        offset += 512 + (size + 511) // 512 * 512
    return bytes(raw)


def control_version(control_gz):
    raw = gzip.decompress(control_gz)
    found = re.search(rb"^Version:\s*(\S+)", raw, re.M)
    return found.group(1).decode() if found else None


def normalize(data):
    members = read_ar(data)
    control = next((body for header, body in members if header[:16].strip().rstrip(b"/") == b"control.tar.gz"), None)
    if control is None:
        raise ValueError("control.tar.gz yok")
    mtime = stamp(control_version(control))
    fixed = []
    for header, body in members:
        name = header[:16].strip().rstrip(b"/")
        if name.endswith(b".tar.gz"):
            body = gzip.compress(fix_tar(gzip.decompress(body), mtime), compresslevel=9, mtime=mtime)
        fixed.append((header, body))
    return write_ar(fixed, mtime)


def source(name):
    """A file as packaged: text always with \\n, whatever the checkout has."""
    with open(os.path.join(ROOT, FILES[name]), "rb") as f:
        data = f.read()
    return data.replace(b"\r\n", b"\n") if name.endswith(TEXT) else data


def packaged(ipk):
    """The app's files in a package, by name."""
    app = json.loads(source("appinfo.json"))["id"]
    for header, body in read_ar(ipk):
        if header[:16].strip().rstrip(b"/") != b"data.tar.gz":
            continue
        with tarfile.open(fileobj=io.BytesIO(body), mode="r:gz") as tar:
            prefix = "usr/palm/applications/" + app + "/"
            return {m.name.lstrip("./")[len(prefix):]: tar.extractfile(m).read()
                    for m in tar.getmembers() if m.isfile() and m.name.lstrip("./").startswith(prefix)}
    raise ValueError("data.tar.gz yok")


def check():
    with open(TARGET, "rb") as f:
        found = packaged(f.read())
    wanted = {name: source(name) for name in FILES}
    stale = sorted(name for name in set(found) | set(wanted) if found.get(name) != wanted.get(name))
    if stale:
        print("assets/tv/lg-receiver.ipk eski: " + ", ".join(stale) + " (python tool/package_lg_receiver.py)", file=sys.stderr)
        return 1
    print("assets/tv/lg-receiver.ipk güncel")
    return 0


def build(packager):
    with tempfile.TemporaryDirectory() as folder:
        app, out = os.path.join(folder, "app"), os.path.join(folder, "out")
        os.makedirs(app)
        os.makedirs(out)
        for name in FILES:
            with open(os.path.join(app, name), "wb") as f:
                f.write(source(name))
        # -n: not minified, so the package can be compared with the source.
        subprocess.run([packager, app, "-o", out, "-n"], check=True)
        made = [name for name in os.listdir(out) if name.endswith(".ipk")]
        if len(made) != 1:
            raise SystemExit("LG paketi oluşmadı")
        with open(os.path.join(out, made[0]), "rb") as f:
            data = normalize(f.read())
    with open(TARGET, "wb") as f:
        f.write(data)
    return check()


def main(argv):
    if argv[1:] == ["--check"]:
        return check()
    packager = argv[1] if len(argv) == 2 else shutil.which("ares-package")
    if len(argv) > 2 or not packager:
        print(__doc__, file=sys.stderr)
        return 2
    return build(packager)


if __name__ == "__main__":
    sys.exit(main(sys.argv))
