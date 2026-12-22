#!/bin/bash
# What makes this Search. Runs in chromium/src after titanium.sh.
set -e
source $SCRIPT_DIR/versions.sh

# Every step checks that it changed something, so a new Chromium version can't drop one silently.
change() { # file, sed expression
    local before=$(sha1sum < "$1")
    sed -i "$2" "$1"
    [ "$before" != "$(sha1sum < "$1")" ] || { echo "search.sh: nothing changed in $1 for: $2" >&2; exit 1; }
}

RES=chrome/android/java/res_titanium_base

# ---- Name ----
change $RES/values/channel_constants.xml 's|Titanium search|Search|;s|Titanium|Search|'
grep -rlZ --include=*.grd --include=*.grdp --include=*.xtb -w Titanium chrome components ui titanium | xargs -0 sed -i 's/\bTitanium\b/Search/g'

# ---- Icon ----
cp $SCRIPT_DIR/res/drawable/themed_app_icon.xml $RES/drawable/themed_app_icon.xml
draw() { # file, plate
    local w=$(identify -format %w "$1")
    sed "s|<!--plate-->|$2|" $SCRIPT_DIR/res/mark.svg | rsvg-convert -w $w -h $w -o "$1" -
}
for f in $(find $RES -name 'layered_app_icon.png'); do draw $f ''; done
for f in $(find $RES -name 'layered_app_icon_background.png'); do
    w=$(identify -format %w $f); echo '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1 1"><rect width="1" height="1" fill="#fff"/></svg>' | rsvg-convert -w $w -h $w -o $f -
done
for f in $(find $RES -name 'app_icon.png'); do
    w=$(identify -format %w $f)
    sed 's|viewBox="0 0 108 108"|viewBox="18 18 72 72"|;s|<!--plate-->|<circle cx="54" cy="54" r="34" fill="#fff"/>|' $SCRIPT_DIR/res/mark.svg | rsvg-convert -w $w -h $w -o $f -
done

# ---- Address bar at the bottom ----
BAR=chrome/browser/ui/android/toolbar/java/src/org/chromium/chrome/browser/toolbar/settings/AddressBarPreference.java
change $BAR '/int DEFAULT_POSITION_AND_SOURCE =$/{n;s|TOP_SETTINGS|BOTTOM_SETTINGS|}'

# ---- Greys, and no colours taken from the wallpaper ----
python3 $SCRIPT_DIR/ci/greys.py ui/android/java/res/values/color_palette.xml
change chrome/android/java/src/org/chromium/chrome/browser/ChromeBaseAppCompatActivity.java '/protected boolean shouldApplyDynamicColors() {/{n;s|true|false|}'
change chrome/android/java/src/org/chromium/chrome/browser/ChromeTabbedActivity.java '/protected boolean shouldApplyDynamicColors() {/{n;s|!isIncognitoWindow()|false|}'
change chrome/android/java/src/org/chromium/chrome/browser/document/ChromeLauncherActivity.java '/DynamicColors/d'

# ---- Search's mark on the start page ----
mkdir -p chrome/android/java/res/drawable; cp $SCRIPT_DIR/src/res/drawable/search_mark.xml chrome/android/java/res/drawable/search_mark.xml
change chrome/android/chrome_java_resources.gni 's|^  "java/res/drawable/acute_24dp.xml",|&\n  "java/res/drawable/search_mark.xml",|'
change chrome/android/java/res/layout/new_tab_page_layout.xml '/<!-- Search box -->/i\
    <ImageView\
        android:layout_width="96dp"\
        android:layout_height="43.5dp"\
        android:layout_gravity="center_horizontal"\
        android:layout_marginTop="72dp"\
        android:importantForAccessibility="no"\
        android:src="@drawable/search_mark" />\
'

# ---- "yt cats", and pages by name, in the address bar ----
cp $SCRIPT_DIR/src/omnibox/site_search.inc components/omnibox/browser/search_app_sites.inc
B=components/omnibox/browser/builtin_provider.cc
change $B 's|^const int BuiltinProvider::kRelevance = 860;|#include "components/omnibox/browser/search_app_sites.inc"\n\n&|'
change $B 's|^  if (input.type() != metrics::OmniboxInputType::QUERY) {|  search_app::AddMatches(this, input, \&matches_);\n  if (!matches_.empty()) {\n    return;\n  }\n\n&|'

# ---- Updates from GitHub ----
mkdir -p chrome/android/java/src/org/chromium/chrome/browser/search_app
sed "s|@@RELEASE@@|$RELEASE|" $SCRIPT_DIR/src/java/SearchUpdates.java > chrome/android/java/src/org/chromium/chrome/browser/search_app/SearchUpdates.java
change chrome/android/chrome_java_sources.gni 's|^  "java/src/org/chromium/chrome/browser/about_settings/AboutChromeSettings.java",|&\n  "java/src/org/chromium/chrome/browser/search_app/SearchUpdates.java",|'
change chrome/android/java/src/org/chromium/chrome/browser/ChromeTabbedActivity.java 's|^            super.finishNativeInitialization();|&\n            if (!isIncognitoWindow()) {\n                org.chromium.chrome.browser.search_app.SearchUpdates.checkDaily(this, url -> getTabCreator(false).launchUrl(url, TabLaunchType.FROM_CHROME_UI));\n            }|'
change chrome/android/java/src/org/chromium/chrome/browser/about_settings/AboutChromeSettings.java '/^        p = findPreference(PREF_LEGAL_INFORMATION);/i\
        Preference updates = new Preference(requireContext());\
        updates.setTitle("Check for updates");\
        updates.setSummary("Release " + org.chromium.chrome.browser.search_app.SearchUpdates.RELEASE);\
        updates.setOnPreferenceClickListener(\
                pref -> {\
                    Context context = requireContext();\
                    org.chromium.chrome.browser.search_app.SearchUpdates.check(\
                            getActivity(),\
                            url -> context.startActivity(\
                                    new android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))\
                                            .setPackage(context.getPackageName())),\
                            /* quiet= */ false);\
                    return true;\
                });\
        getPreferenceScreen().addPreference(updates);\
'
