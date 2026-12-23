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

# ---- The bar: one extensions button, and room for the address ----
# New extensions stay inside the extensions button. You can still pin one to the bar.
change chrome/browser/ui/toolbar/toolbar_actions_model.cc '/^  bool is_toggle_on =$/{N;s|=\n.*|= false;|}'
# Home and new tab are both in the menu. Settings has a switch to put each one back.
change chrome/android/java/src/org/chromium/chrome/browser/homepage/HomepageManager.java 's|boolean defaultEnabled = !isDesktopExceptionEnabled();|boolean defaultEnabled = false;|'
change chrome/browser/ui/android/toolbar/java/src/org/chromium/chrome/browser/toolbar/adaptive/AdaptiveToolbarPrefs.java 's|readBoolean(ADAPTIVE_TOOLBAR_CUSTOMIZATION_ENABLED, true)|readBoolean(ADAPTIVE_TOOLBAR_CUSTOMIZATION_ENABLED, false)|'

# ---- A Chrome Web Store that fits a phone ----
python3 - <<PY
import os
src = os.environ["SCRIPT_DIR"] + "/src/store/"
out = open(src + "store_fit.inc").read().replace("@@SCRIPT@@", open(src + "store.js").read().strip())
out = out.replace("@@ADDONS@@", open(src + "../firefox/addons.js").read().strip())
open("chrome/browser/android/search_app_store_fit.inc", "w").write(out)
PY
T=chrome/browser/android/tab_android.cc
change $T 's|^using base::android::AttachCurrentThread;|#include "chrome/browser/android/search_app_store_fit.inc"\n\n&|'
change $T '/^void TabAndroid::InitWebContents($/,/^}/s|^  night_mode::WebContentsThemeClient::CreateForWebContents(web_contents_.get());|&\n  search_app::StoreFit::CreateForWebContents(web_contents_.get());|'
change content/browser/web_contents/web_contents_impl.cc 's|^    prefs.viewport_meta_enabled = !is_request_android_desktop_site;|&\n    // Search: the store says it is for computers, but lays itself out for the width it gets.\n    if (GetController().GetVisibleEntry()->GetURL().host() ==\n        "chromewebstore.google.com") {\n      prefs.viewport_meta_enabled = true;\n    }|'

# ---- Add-ons from addons.mozilla.org ----
D=chrome/browser/download
cp $SCRIPT_DIR/src/firefox/firefox_addon.h $D/search_app_firefox_addon.h
python3 - <<PY
import os
src = os.environ["SCRIPT_DIR"] + "/src/firefox/"
out = open(src + "firefox_addon.cc").read().replace("@@COMPAT@@", open(src + "compat.js").read().strip())
open("$D/search_app_firefox_addon.cc", "w").write(out)
PY
change $D/BUILD.gn 's|^    sources += \[ "download_crx_util.cc" \]|&\n    sources += [\n      "search_app_firefox_addon.cc",\n      "search_app_firefox_addon.h",\n    ]\n    deps += [\n      "//components/services/unzip/content",\n      "//components/services/unzip/public/cpp",\n      "//components/services/unzip/public/mojom",\n      "//crypto",\n      "//extensions/browser",\n    ]|'
change $D/chrome_download_manager_delegate.cc 's|^#include "chrome/browser/download/download_crx_util.h"|&\n#include "chrome/browser/download/search_app_firefox_addon.h"|'
change $D/chrome_download_manager_delegate.cc '/^bool ChromeDownloadManagerDelegate::InterceptDownloadIfApplicable(/,/^}/s|^#if BUILDFLAG(ENABLE_OFFLINE_PAGES)|#if BUILDFLAG(ENABLE_EXTENSIONS_CORE)\n  if (search_app::AddFirefoxAddon(profile_, web_contents, url)) {\n    return true;\n  }\n#endif\n\n&|'
# The extensions page says where they come from, and doesn't call that unknown.
G=chrome/browser/extensions/api/developer_private/extension_info_generator.cc
change $G 's|^#include "chrome/browser/extensions/api/developer_private/developer_private_api.h"|#include "chrome/browser/download/search_app_firefox_addon.h"\n&|'
change $G 's|^  // Location text.$|  const bool firefox_addon =\n      search_app::IsFirefoxAddon(browser_context_, extension);\n  if (firefox_addon) {\n    info.location = developer::Location::kFromStore;\n    info.location_text = "Firefox Add-ons";\n  }\n\n&|'
C=chrome/browser/extensions/extension_safety_check_utils.cc
change $C 's|^#include "chrome/browser/extensions/api/developer_private/developer_private_api.h"|#include "chrome/browser/download/search_app_firefox_addon.h"\n&|'
change $C '/^bool SafetyCheckShouldShowOffstoreExtension(/,/^}/s|^  // Leave command-line extensions out|  if (search_app::IsFirefoxAddon(profile, extension)) {\n    return false;\n  }\n&|'
# Their updates come along whenever the engine looks for updates to extensions.
U=chrome/browser/extensions/updater/extension_updater.cc
change $U 's|^#include "chrome/browser/extensions/updater/extension_updater_factory.h"|#include "chrome/browser/download/search_app_firefox_addon.h"\n&|'
change $U 's|^  const bool is_full_check = params.ids.empty();|&\n  if (is_full_check) {\n    search_app::UpdateFirefoxAddons(profile_, params.install_immediately);\n  }|'

# The puzzle piece gets a line through it where you turned extensions off. On the browser's own pages they
# never run, and there it looked like something was broken.
change chrome/browser/ui/extensions/extensions_toolbar_view_model.cc '/^  if (actions_model->IsRestrictedUrl(url)) {/{n;s|kAllExtensionsBlocked|kDefault|}'
