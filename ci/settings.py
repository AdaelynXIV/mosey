"""Puts the settings in order: what each page is called, what it's about, and which rows sit together."""
import re

MAIN = "chrome/android/java/res/xml/main_preferences.xml"
OURS = "org.chromium.chrome.browser.search_app."
ROW = "org.chromium.components.browser_ui.settings.ChromeBasePreference"
SOURCES = "chrome/android/java/src/org/chromium/chrome/browser/settings/"

# Section, then key, what it's about, and other words people may search for.
SECTIONS = {
    "Look and feel": [
        ("appearance", "Colours, dark mode and toolbar", "theme, amoled, black, wallpaper"),
        ("search_start", "Your picture and pinned sites", "new tab, wallpaper, background"),
        ("tabs", "Groups, sorting and old tabs", "archive, inactive, nsfw"),
        ("address_bar", None, "top, bottom, toolbar"),
    ],
    "Browsing": [
        ("search_features", "What to block, and videos in the background", "adblock, consent, youtube"),
        ("search_links", "Peek, tracking, AMP and opening apps", "preview, glance"),
        ("downloads", "Where files go", "folder, sd card"),
    ],
    "Search": [
        ("search_engine", None, "google, duckduckgo, bing"),
        ("search_shortcuts", "Type yt cats to search YouTube for cats", "bang, keyword"),
        ("homepage", None, "home button"),
    ],
    "Privacy": [
        ("privacy", "Browsing data, safe browsing and secure connections", "clear, history, incognito, dns"),
        ("content_settings", "Permissions, cookies and what sites may do", "camera, location, javascript, popups"),
        ("notifications", "Which ones Android shows", "alerts"),
        ("autofill_and_passwords", "What Mosey fills in for you", "login, card, address"),
    ],
    "Mosey": [
        ("default_browser", "Open links from other apps in Mosey", None),
        ("on_startup", None, "launch, continue"),
        ("glic", None, None),
        ("accessibility", "Text size and zoom", "font, contrast"),
        ("languages", "For Mosey, and for translating pages", "translate"),
        ("developer", None, None),
        ("about_chrome", "Version and updates", "update, licence"),
    ],
}
NEW = {
    "search_start": ("SearchStartSettings", "Start page"),
    "search_features": ("SearchSettings", "Ads, cookies and videos"),
    "search_links": ("SearchLinksSettings", "Links"),
    "search_shortcuts": ("SearchShortcutsSettings", "Address bar shortcuts"),
}


def edit(path, *changes):
    text = open(path).read()
    for old, new in changes:
        assert text.count(old) == 1, (path, old)
        text = text.replace(old, new)
    open(path, "w").write(text)


text = open(MAIN).read()
rows = {}
for tag in re.findall(r"    <[\w.]+\s[^>]*/>\n", text):
    rows[re.search(r'android:key="(\w+)"', tag)[1]] = tag
head = text[: text.index("    <")]
for key, (page, title) in NEW.items():
    rows[key] = (
        f'    <{ROW}\n        android:fragment="{OURS}{page}"\n        android:key="{key}"\n'
        f'        android:order="0"\n        android:title="{title}"/>\n'
    )
out = []
place = 0


def add(tag):
    global place
    out.append(re.sub(r'android:order="\d+"', f'android:order="{place}"', tag))
    place += 1


for key in ("settings_promo_card", "account_and_google_services_section", "sign_in", "google_services"):
    add(rows.pop(key))
for section, keys in SECTIONS.items():
    out.append(
        f'    <{ROW}Category\n        android:key="search_section_{section.split()[0].lower()}"\n'
        f'        android:order="{place}"\n        android:title="{section}"/>\n'
    )
    place += 1
    for key, about, words in keys:
        extra = ""
        if about:
            extra += f'\n        android:summary="{about}"'
        if words:
            extra += f'\n        app:keywords="{words}"'
        tag = rows.pop(key)
        if about:
            tag = re.sub(r'\s+android:summary="[^"]*"', "", tag)
        add(re.sub(r"\s*/>\n$", extra + "/>\n", tag))
# The headings that were there, and a page that isn't shown. Something still looks for that one.
assert set(rows) == {"basics_section", "advanced_section", "safety_hub"}, set(rows)
add(rows["safety_hub"])
open(MAIN, "w").write(head + "\n".join(out) + "\n</PreferenceScreen>\n")

switch = """
    <{ours}{kind}
        android:key="{key}"
        android:persistent="false"{order}
        android:title="{title}"{more} />
"""


def row(kind, key, title, about="", words="", order=None):
    more = f'\n        android:summary="{about}"' if about else ""
    more += f'\n        app:keywords="{words}"' if words else ""
    place = "" if order is None else f'\n        android:order="{order}"'
    return switch.format(ours=OURS, kind=kind, key=key, title=title, more=more, order=place)


# Colours go with the rest of how it looks, under the choice between light and dark.
path = "chrome/android/java/res/xml/appearance_preferences.xml"
text = open(path).read()
text = re.sub(
    r'android:order="([1-9])"', lambda m: f'android:order="{int(m[1]) + 3}"', text)
text = text.replace(
    'xmlns:android="http://schemas.android.com/apk/res/android"',
    'xmlns:android="http://schemas.android.com/apk/res/android"\n'
    '    xmlns:app="http://schemas.android.com/apk/res-auto"', 1)
new = row("SearchList", "search_colour", "Colour", words="theme, accent, wallpaper", order=1)
new += row("SearchSwitch", "search_black", "Black background in dark mode",
           "Uses less battery on AMOLED screens", "oled, theme", order=2)
new += row("SearchSwitch", "search_frame", "Frame around pages",
           "Pages sit in the colour of your theme with round corners. When this is off, they go all the "
           "way to the sides.", "border, edge, card", order=3)
open(path, "w").write(text.replace("\n</PreferenceScreen>", new + "\n</PreferenceScreen>"))

path = "chrome/android/features/tab_ui/java/res/xml/tabs_settings.xml"
text = open(path).read()
new = row("SearchSwitch", "search_sidebar", "Show tabs in a sidebar",
          "The tab button opens your pinned sites and tabs at the side. When this is off, it opens all "
          "tabs in a grid.", "vertical tabs, drawer, grid")
new += row("SearchSwitch", "search_sort_tabs", "Sort tabs into groups when Mosey starts",
          "Puts loose tabs in groups such as Social media, Shopping and NSFW. You can also sort from "
          "the menu where you see all your tabs.", "category, organise")
at = text.index("    <org.chromium")
open(path, "w").write(text[:at] + new.lstrip("\n") + text[at:])

edit(
    SOURCES + "search/SearchIndexProviderRegistry.java",
    (
        "                    AboutChromeSettings.SEARCH_INDEX_DATA_PROVIDER,\n",
        "                    AboutChromeSettings.SEARCH_INDEX_DATA_PROVIDER,\n"
        + "".join(f"                    {OURS}{page}.SEARCH_INDEX_DATA_PROVIDER,\n" for page, _ in NEW.values()),
    ),
)

icons = {
    "search_start": ("ic_add_box_rounded_corner", "PINK"),
    "search_features": ("settings_security_24dp", "BLUE"),
    "search_links": ("ic_open_in_new_20dp", "CYAN"),
    "search_shortcuts": ("ic_edit_24dp", "PURPLE"),
}
first = "                    Map.entry(\n                            MainSettings.PREF_SEARCH_ENGINE,"
new = "".join(
    f'                    Map.entry(\n                            "{key}",\n'
    f"                            new RowIcon(R.drawable.{icon}, IconColor.{colour})),\n"
    for key, (icon, colour) in icons.items()
)
edit(SOURCES + "SettingsIconFactory.java", (first, new + first))
# Grey rows look turned off next to the others.
path = SOURCES + "SettingsIconFactory.java"
text = open(path).read()
for key, colour in {
    "CONTENT_SETTINGS": "PURPLE", "ADDRESS_BAR": "ORANGE", "HOMEPAGE": "PURPLE", "DOWNLOADS": "BLUE",
    "PRIVACY": "CYAN", "NOTIFICATIONS": "CYAN", "SEARCH_ENGINE": "PURPLE",
}.items():
    text, found = re.subn(
        rf"(MainSettings\.PREF_{key},\s+new RowIcon\(\s*R\.drawable\.\w+, IconColor\.)\w+",
        rf"\g<1>{colour}", text)
    assert found == 1, key
open(path, "w").write(text)
