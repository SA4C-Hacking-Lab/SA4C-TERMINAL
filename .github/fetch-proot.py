#!/usr/bin/env python3
"""Puts Termux's proot (which carries the Android fixes upstream proot lacks) into the APK assets."""
import hashlib, io, lzma, os, shutil, subprocess, sys, tarfile, tempfile, urllib.request

BASE = os.environ.get("TERMUX_REPO", "https://packages.termux.dev/apt/termux-main")
OUT = "app/src/main/assets/proot"


def get(url):
    req = urllib.request.Request(url, headers={"User-Agent": "sa4c-build"})
    with urllib.request.urlopen(req, timeout=60) as r:
        return r.read()


index = {}
for block in get(BASE + "/dists/stable/main/binary-aarch64/Packages").decode().split("\n\n"):
    fields = dict(l.split(": ", 1) for l in block.splitlines() if ": " in l and not l.startswith(" "))
    if "Package" in fields:
        index[fields["Package"]] = fields

todo, done = ["proot"], set()
shutil.rmtree(OUT, ignore_errors=True)
os.makedirs(OUT + "/lib")
while todo:
    name = todo.pop()
    if name in done:
        continue
    done.add(name)
    pkg = index[name]
    for dep in pkg.get("Depends", "").split(","):
        dep = dep.split("|")[0].split("(")[0].strip()
        if dep:
            todo.append(dep)
    data = get(BASE + "/" + pkg["Filename"])
    if hashlib.sha256(data).hexdigest() != pkg["SHA256"]:
        sys.exit("checksum mismatch: " + name)
    with tempfile.TemporaryDirectory() as tmp:
        deb = os.path.join(tmp, "p.deb")
        open(deb, "wb").write(data)
        root = os.path.join(tmp, "root")
        subprocess.run(["dpkg-deb", "-x", deb, root], check=True)
        usr = os.path.join(root, "data/data/com.termux/files/usr")
        for src, dst in (("bin/proot", "proot"), ("libexec/proot/loader", "loader"), ("libexec/proot/loader32", "loader32")):
            p = os.path.join(usr, src)
            if os.path.isfile(p):
                shutil.copyfile(p, os.path.join(OUT, dst))
        lib = os.path.join(usr, "lib")
        if os.path.isdir(lib):
            for f in os.listdir(lib):
                if ".so" in f and os.path.isfile(os.path.join(lib, f)):
                    shutil.copyfile(os.path.join(lib, f), os.path.join(OUT, "lib", f))  # follows links
    print("bundled", name, pkg["Version"])

for need in ("proot", "loader"):
    if not os.path.isfile(os.path.join(OUT, need)):
        sys.exit("missing " + need)
