"""Gives every source file a steady date.

The compiler tool decides what to redo from file dates, and a fresh download gives every file a new one.
Untouched files get one fixed date. Files Search or Titanium changes keep the date of their last real change.
"""
import hashlib, json, os, subprocess, time

OLD = 1767225600  # 1 January 2026
saved_path = "out/Default/.search_times.json"
saved = json.load(open(saved_path)) if os.path.exists(saved_path) else {}


def git(*a):
    return subprocess.run(["git", *a], capture_output=True, text=True, check=True).stdout.split("\0")


# Asked before any date is touched. Afterwards git would have to read every file again to be sure.
changed = set(git("diff", "--name-only", "-z", "--ignore-submodules", os.environ["VERSION"]))
changed |= set(git("ls-files", "-z", "--others", "--exclude-standard"))

count = 0
for root, dirs, files in os.walk("."):
    if root == "./out":
        dirs[:] = []
        continue
    dirs[:] = [d for d in dirs if d != ".git"]
    for f in files:
        try:
            os.utime(os.path.join(root, f), (OLD, OLD), follow_symlinks=False)
            count += 1
        except OSError:
            pass

now = int(time.time())
table = {}
for path in sorted(changed):
    if not path or path.startswith("out/") or os.path.islink(path) or not os.path.isfile(path):
        continue
    digest = hashlib.sha1(open(path, "rb").read()).hexdigest()
    old = saved.get(path)
    when = old[1] if old and old[0] == digest else (now if saved else OLD)
    table[path] = [digest, when]
    os.utime(path, (when, when))
# A file that went back to how Chromium ships it has changed too.
for path in set(saved) - set(table):
    if os.path.isfile(path):
        os.utime(path, (now, now))
json.dump(table, open(saved_path, "w"))
print(f"{count} files, {len(table)} changed ones, {sum(1 for v in table.values() if v[1] == now)} new since last time")
