#!/usr/bin/env python3
"""Puts LoxyOS on top of a synced Android 17 source tree.

    apply.py REPOSITORY TREE [emulator|begonia] [--check]

Copies src/ to its place in the tree and takes away what REMOVED lists. Files that are already right are not touched, so the
next build stays small. What an earlier run put there and LoxyOS no longer has goes back to Android's own version.
--check changes nothing and says what is different.
"""
import filecmp
import os
import shutil
import subprocess
import sys

# Only for the phone; the emulator does not have the projects these need.
PHONE = ("device/redmi/begonia/", "device/mediatek/sepolicy/", "hardware/mediatek/")
LIST = ".loxy-applied"


def same(a, b):
    if os.path.islink(a) or os.path.islink(b):
        return os.path.islink(a) and os.path.islink(b) and os.readlink(a) == os.readlink(b)
    return os.path.isfile(b) and filecmp.cmp(a, b, shallow=False) and os.access(a, os.X_OK) == os.access(b, os.X_OK)


def put(a, b):
    os.makedirs(os.path.dirname(b), exist_ok=True)
    if os.path.lexists(b):
        os.remove(b)
    if os.path.islink(a):
        os.symlink(os.readlink(a), b)
    else:
        shutil.copy(a, b)


def project(tree, path):
    """The git project of the tree that holds the file, or None."""
    d = os.path.dirname(os.path.join(tree, path))
    while len(d) > len(tree):
        if os.path.exists(os.path.join(d, ".git")):
            return d
        d = os.path.dirname(d)
    return None


def give_back(tree, path):
    """Android's own version of the file, or no file when Android has none."""
    full, home = os.path.join(tree, path), project(tree, path)
    if home:
        rel = os.path.relpath(full, home)
        if subprocess.run(["git", "-C", home, "checkout", "-q", "HEAD", "--", rel], capture_output=True).returncode == 0:
            return
    if os.path.lexists(full):
        os.remove(full)


def main():
    words = [a for a in sys.argv[1:] if not a.startswith("--")]
    check = "--check" in sys.argv
    if len(words) < 2:
        raise SystemExit(__doc__)
    here, tree = (os.path.abspath(w) for w in words[:2])
    target = words[2] if len(words) > 2 else "emulator"
    src = os.path.join(here, "src")

    wanted = []
    for d, _, files in os.walk(src):
        for f in files:
            wanted.append(os.path.relpath(os.path.join(d, f), src))
        for s in os.listdir(d):
            if os.path.islink(os.path.join(d, s)) and os.path.isdir(os.path.join(d, s)):
                wanted.append(os.path.relpath(os.path.join(d, s), src))
    if target != "begonia":
        wanted = [w for w in wanted if not w.startswith(PHONE)]
    with open(os.path.join(here, "REMOVED"), encoding="utf-8") as f:
        gone = [x.strip() for x in f if x.strip()]
    record = os.path.join(tree, LIST)
    before = set()
    if os.path.exists(record):
        with open(record, encoding="utf-8") as f:
            before = {x.rstrip("\n") for x in f if x.strip()}

    new = [w for w in wanted if not same(os.path.join(src, w), os.path.join(tree, w))]
    extra = [g for g in gone if os.path.lexists(os.path.join(tree, g))]
    old = sorted(before - set(wanted) - set(gone))
    print("LoxyOS: %d files, %d to copy, %d to remove, %d to give back" % (len(wanted), len(new), len(extra), len(old)))
    if check:
        for w in (new + extra + old)[:40]:
            print("  " + w)
        sys.exit(1 if new or extra or old else 0)

    for w in old:
        give_back(tree, w)
    for w in new:
        put(os.path.join(src, w), os.path.join(tree, w))
    for w in extra:
        os.remove(os.path.join(tree, w))
    if target == "begonia":
        link = os.path.join(tree, "device/mediatek/sepolicy_vndr")
        if not os.path.lexists(link):
            os.symlink("sepolicy", link)
    with open(record, "w", encoding="utf-8") as f:
        f.write("\n".join(sorted(wanted) + gone) + "\n")


if __name__ == "__main__":
    main()
