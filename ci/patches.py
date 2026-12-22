"""Picks the Vanadium patches to use, and gives them Titanium's names, as Titanium's own build does."""
import fnmatch, glob, os

LEAVE_OUT = [
    "*trichrome-apk-build-targets.patch", "*trichrome-browser-apk-targets.patch",
    "*detailed-language*.patch", "*supported-language*.patch",
    "*javascript-optimizer-site-setting.patch", "*javascript-optimizer-settings-UI.patch",
    "*component-updates.patch",
    *(f"*{w}*.patch" for w in ("pdf", "PDF", "for-content-public", "toolbar-button", "configs-from-config-app",
                               "config-app-parsing", "new-tab-card", "predictive-back")),
    # Search starts with Google, as the Android app does. You can change it in Settings.
    "*set-default-search-engine-to-DuckDuckGo.patch",
]

os.makedirs("vanadium/use", exist_ok=True)
used = 0
for path in sorted(glob.glob("vanadium/patches/*.patch")):
    name = os.path.basename(path)
    if any(fnmatch.fnmatchcase(name, p) for p in LEAVE_OUT):
        continue
    data = open(path, "rb").read()
    for a, b in ((b"VANADIUM", b"TITANIUM"), (b"Vanadium", b"Titanium"), (b"vanadium", b"titanium")):
        data = data.replace(a, b)
    open(f"vanadium/use/{name}", "wb").write(data)
    used += 1
print(f"{used} patches")
