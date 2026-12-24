#!/bin/bash
# What makes this Mosey. Runs in chromium/src after titanium.sh.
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
change $RES/values/channel_constants.xml 's|Titanium search|Mosey|;s|Titanium|Mosey|'
grep -rlZ --include=*.grd --include=*.grdp --include=*.xtb -w Titanium chrome components ui titanium | xargs -0 sed -i 's/\bTitanium\b/Mosey/g'

# ---- Icon ----
cp $SCRIPT_DIR/res/drawable/themed_app_icon.xml $RES/drawable/themed_app_icon.xml
draw() { # file, plate
    local w=$(identify -format %w "$1")
    sed "s|<!--plate-->|$2|" $SCRIPT_DIR/res/mark.svg | rsvg-convert -w $w -h $w -o "$1" -
}
for f in $(find $RES -name 'layered_app_icon.png'); do draw $f ''; done
for f in $(find $RES -name 'layered_app_icon_background.png'); do
    w=$(identify -format %w $f); echo '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1 1"><rect width="1" height="1" fill="#141414"/></svg>' | rsvg-convert -w $w -h $w -o $f -
done
for f in $(find $RES -name 'app_icon.png'); do
    w=$(identify -format %w $f)
    sed 's|viewBox="0 0 108 108"|viewBox="18 18 72 72"|;s|<!--plate-->|<circle cx="54" cy="54" r="34" fill="#141414"/>|' $SCRIPT_DIR/res/mark.svg | rsvg-convert -w $w -h $w -o $f -
done

# ---- Address bar at the bottom ----
BAR=chrome/browser/ui/android/toolbar/java/src/org/chromium/chrome/browser/toolbar/settings/AddressBarPreference.java
change $BAR '/int DEFAULT_POSITION_AND_SOURCE =$/{n;s|TOP_SETTINGS|BOTTOM_SETTINGS|}'

# ---- Colours: greys, and none taken from the wallpaper ----
python3 $SCRIPT_DIR/ci/greys.py ui/android/java/res/values/color_palette.xml
# Unless you pick a colour. Incognito always stays as it is.
A=chrome/android/java/src/org/chromium/chrome/browser/ChromeBaseAppCompatActivity.java
change $A '/^        if (shouldApplyDynamicColors()) {$/,/^        }$/c\        org.chromium.chrome.browser.search_app.SearchThemes.apply(this, shouldApplyDynamicColors());'
change chrome/android/java/src/org/chromium/chrome/browser/document/ChromeLauncherActivity.java '/DynamicColors/d'

# ---- Mosey's mark on the start page ----
mkdir -p chrome/android/java/res/drawable; cp $SCRIPT_DIR/src/res/drawable/search_mark.xml chrome/android/java/res/drawable/search_mark.xml
change chrome/android/chrome_java_resources.gni 's|^  "java/res/drawable/acute_24dp.xml",|&\n  "java/res/drawable/search_mark.xml",|'
change chrome/android/java/res/layout/new_tab_page_layout.xml '/<!-- Search box -->/i\
    <org.chromium.chrome.browser.search_app.SearchStart\
        android:layout_width="match_parent"\
        android:layout_height="wrap_content" />\
'

# ---- "yt cats", and pages by name, in the address bar ----
cp $SCRIPT_DIR/src/omnibox/site_search.inc components/omnibox/browser/search_app_sites.inc
B=components/omnibox/browser/builtin_provider.cc
change $B 's|^const int BuiltinProvider::kRelevance = 860;|#include "components/omnibox/browser/search_app_sites.inc"\n\n&|'
change $B 's|^  if (input.type() != metrics::OmniboxInputType::QUERY) {|  search_app::AddMatches(this, client_->GetPrefs(), input, \&matches_);\n  if (!matches_.empty()) {\n    return;\n  }\n\n&|'

# ---- Updates from GitHub ----
mkdir -p chrome/android/java/src/org/chromium/chrome/browser/search_app
sed "s|@@RELEASE@@|$RELEASE|" $SCRIPT_DIR/src/java/SearchUpdates.java > chrome/android/java/src/org/chromium/chrome/browser/search_app/SearchUpdates.java
change chrome/android/java/AndroidManifest.xml 's|^    <uses-permission android:name="android.permission.INTERNET"/>|&\n    <uses-permission android:name="android.permission.UPDATE_PACKAGES_WITHOUT_USER_ACTION"/>|'
change chrome/android/java/src/org/chromium/chrome/browser/ChromeTabbedActivity.java 's|^            super.finishNativeInitialization();|&\n            if (!isIncognitoWindow()) {\n                org.chromium.chrome.browser.search_app.SearchUpdates.checkDaily(this);\n            }|'
change chrome/android/java/src/org/chromium/chrome/browser/about_settings/AboutChromeSettings.java '/^        p = findPreference(PREF_LEGAL_INFORMATION);/i\
        Preference updates = new Preference(requireContext());\
        updates.setTitle("Check for updates");\
        updates.setSummary("Release " + org.chromium.chrome.browser.search_app.SearchUpdates.RELEASE);\
        updates.setOnPreferenceClickListener(\
                pref -> {\
                    org.chromium.chrome.browser.search_app.SearchUpdates.check(\
                            getActivity(), /* quiet= */ false);\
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
out = out.replace("@@AMP@@", open(src + "../links/amp.js").read().strip())
out = out.replace("@@COOKIES@@", open(src + "../cookies/consent.js").read().strip())
open("chrome/browser/android/search_app_store_fit.inc", "w").write(out)
PY
T=chrome/browser/android/tab_android.cc
change $T 's|^using base::android::AttachCurrentThread;|#include "chrome/browser/android/search_app_store_fit.inc"\n\n&|'
change $T '/^void TabAndroid::InitWebContents($/,/^}/s|^  night_mode::WebContentsThemeClient::CreateForWebContents(web_contents_.get());|&\n  search_app::StoreFit::CreateForWebContents(web_contents_.get());|'
change content/browser/web_contents/web_contents_impl.cc 's|^    prefs.viewport_meta_enabled = !is_request_android_desktop_site;|&\n    // Mosey: the store says it is for computers, but lays itself out for the width it gets.\n    if (GetController().GetVisibleEntry()->GetURL().host() ==\n        "chromewebstore.google.com") {\n      prefs.viewport_meta_enabled = true;\n    }|'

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

# ---- Settings that only Mosey has ----
S=chrome/android/java/src/org/chromium/chrome/browser/search_app
python3 - <<PY
import os, re
root = os.environ["SCRIPT_DIR"] + "/src/"
sites = re.findall(r'\{"([^"]+)", "[^"]+", "[^"]+", "([^"]+)"\}', open(root + "omnibox/site_search.inc").read())
assert len(sites) > 10
rows = "\n".join(f'        {{"{word}", "{name}"}},' for name, word in sites)
tracking = [l.split() for l in open(root + "links/tracking.txt") if l.strip() and l[0] != "#"]
assert len(tracking) > 40
pairs = [(l[0] if len(l) == 2 else "", l[-1]) for l in tracking]
trackers = "\n".join(f'        {{"{a}", "{b}"}},' for a, b in pairs)
text = open(root + "links/clean_links.inc").read()
text = text.replace("@@TRACKERS@@", "\n".join(f'    {{"{a}", "{b}"}},' for a, b in pairs))
open("chrome/browser/search_app_clean_links.inc", "w").write(text)
for name in ("SearchThemes", "SearchSettings", "SearchShortcutsSettings", "SearchSite", "SearchTabs", "SearchLinks", "SearchLinksSettings", "SearchSettingsBase", "SearchStart", "SearchStartSettings", "SearchSwitch", "SearchList", "SearchMotion", "SearchFrame", "SearchSidebar"):
    text = open(f"{root}java/{name}.java").read().replace("@@SITES@@", rows).replace("@@TRACKERS@@", trackers)
    open(f"$S/{name}.java", "w").write(text)
PY
change chrome/android/chrome_java_sources.gni 's|^  "java/src/org/chromium/chrome/browser/about_settings/AboutChromeSettings.java",|&\n  "java/src/org/chromium/chrome/browser/search_app/SearchFrame.java",\n  "java/src/org/chromium/chrome/browser/search_app/SearchSidebar.java",\n  "java/src/org/chromium/chrome/browser/search_app/SearchLinks.java",\n  "java/src/org/chromium/chrome/browser/search_app/SearchList.java",\n  "java/src/org/chromium/chrome/browser/search_app/SearchMotion.java",\n  "java/src/org/chromium/chrome/browser/search_app/SearchSwitch.java",\n  "java/src/org/chromium/chrome/browser/search_app/SearchLinksSettings.java",\n  "java/src/org/chromium/chrome/browser/search_app/SearchSettings.java",\n  "java/src/org/chromium/chrome/browser/search_app/SearchSettingsBase.java",\n  "java/src/org/chromium/chrome/browser/search_app/SearchStart.java",\n  "java/src/org/chromium/chrome/browser/search_app/SearchStartSettings.java",\n  "java/src/org/chromium/chrome/browser/search_app/SearchShortcutsSettings.java",\n  "java/src/org/chromium/chrome/browser/search_app/SearchSite.java",\n  "java/src/org/chromium/chrome/browser/search_app/SearchTabs.java",\n  "java/src/org/chromium/chrome/browser/search_app/SearchThemes.java",\n  "java/src/org/chromium/chrome/browser/search_app/SearchUpdates.java",|'
R=chrome/android/java/src/org/chromium/chrome/browser/settings/SettingsFragmentRegistry.java
change $R 's|^        registerMapping("/homepage", HomepageSettings.class);|&\n        registerMapping("/searchFeatures", org.chromium.chrome.browser.search_app.SearchSettings.class);\n        registerMapping("/searchLinks", org.chromium.chrome.browser.search_app.SearchLinksSettings.class);\n        registerMapping("/searchStart", org.chromium.chrome.browser.search_app.SearchStartSettings.class);\n        registerMapping("/searchShortcuts", org.chromium.chrome.browser.search_app.SearchShortcutsSettings.class);|'
python3 - <<PY
import os
path = "chrome/android/java/res/values/styles.xml"
text = open(path).read()
black = "".join(open(os.environ["SCRIPT_DIR"] + "/src/look/" + name).read() for name in ("black.xml", "panels.xml"))
assert text.count("</resources>") == 1
open(path, "w").write(text.replace("</resources>", black + "</resources>"))
PY
change chrome/browser/prefs/browser_prefs.cc 's|^  registry->RegisterBooleanPref(prefs::kRendererAccessibilityEnabled, true);|&\n  registry->RegisterIntegerPref("search.cookie_banners", 0);\n  registry->RegisterBooleanPref("search.background_video", true);\n  registry->RegisterStringPref("search.shortcuts", "[]");\n  registry->RegisterBooleanPref("search.clean_links", true);\n  registry->RegisterBooleanPref("search.skip_amp", true);|'

# ---- Videos that go on when you leave ----
# The page is told that it's still in view, or YouTube and others stop the video themselves.
change chrome/browser/chrome_content_browser_client.cc '/^          AppendExtraCommandLineSwitchesFromPrefs(command_line,$/{n;s|$|\n          if (profile->GetPrefs()->GetBoolean("search.background_video")) {\n            command_line->AppendSwitch("search-background-video");\n          }|}'
W=third_party/blink/renderer/platform/media/web_media_player_impl.cc
change $W '/^bool WebMediaPlayerImpl::ShouldPausePlaybackWhenHidden() const {/,/^}/s|^  // If suspending background video, pause any video|  if (HasVideo() \&\& base::CommandLine::ForCurrentProcess()->HasSwitch(\n                        "search-background-video")) {\n    return !preserve_audio;\n  }\n\n&|'
V=third_party/blink/renderer/core/dom/document.cc
change $V 's|^#include "third_party/blink/renderer/core/dom/document.h"|&\n\n#include "base/command_line.h"\n#include "third_party/blink/renderer/core/html/media/html_video_element.h"|'
python3 - <<PY
import os
path = "$V"
text = open(path).read()
new = open(os.environ["SCRIPT_DIR"] + "/src/video/visibility.inc").read()
old = "bool Document::hidden() const {\n  return !IsPageVisible();\n}\n"
assert text.count(old) == 1
text = text.replace(old, new)
event = "  DispatchEvent(*Event::CreateBubble(event_type_names::kVisibilitychange));\n"
at = text.index(event, text.index("void Document::DidChangeVisibilityState() {"))
end = "      *Event::CreateBubble(event_type_names::kWebkitvisibilitychange));\n"
stop = text.index(end, at) + len(end)
text = text[:at] + "  if (IsPageVisible() || hidden()) {\n" + "".join("  " + l + "\n" for l in text[at:stop].splitlines()) + "  }\n" + text[stop:]
open(path, "w").write(text)
PY

# ---- Ads and trackers ----
# The engine can block them already. It only needs the lists, which ci/prepare.sh gets.
mkdir -p titanium/search_ads
cp $SCRIPT_DIR/src/ads/BUILD.gn titanium/search_ads/BUILD.gn
cp $SCRIPT_DIR/lists/*.txt titanium/search_ads/
LISTS=$(cat titanium/search_ads/*.txt | sha1sum | cut -c1-10)
sed "s|@@LISTS@@|$LISTS|" $SCRIPT_DIR/src/ads/RulesetUpdater.java > titanium/chromium_src/chrome/browser/subresource_filter/ext/android/java/src/org/chromium/chrome/browser/subresource_filter/RulesetUpdater.java
change chrome/android/BUILD.gn '/^  java_group("chrome_public_non_pak_assets") {/{n;s|$|\n      "//titanium/search_ads:search_ads_assets",|}'
# Google's own list would replace these.
change chrome/browser/component_updater/registration.cc '/^    RegisterSubresourceFilterComponent(cus);/d'

# ---- A panel for the site you're on, and tabs sorted into groups ----
change chrome/android/java/res/values/ids.xml 's|^    <item type="id" name="menu_select_tabs" />|&\n    <item type="id" name="search_site_menu_id" />\n    <item type="id" name="search_sort_tabs_menu_id" />|'
M=chrome/android/java/src/org/chromium/chrome/browser/tabbed_mode/TabbedAppMenuPropertiesDelegate.java
python3 - <<PY
import os
path = "$M"
text = open(path).read()
settings = "        modelList.add(buildSettingsItem());\n"
site = """        if (org.chromium.chrome.browser.search_app.SearchSite.isFor(currentTab)) {
            modelList.add(
                    buildSearchItem(
                            R.id.search_site_menu_id,
                            "This site",
                            R.drawable.ic_tune_24dp));
        }
"""
# Both kinds of menu for a page, but not the one for all tabs.
for start in ("private void populatePageModeMenu(", "private void populatePageModeMenuWithSubmenus("):
    at = text.index(settings, text.index("    " + start))
    text = text[:at] + site + text[at:]
sort = """        modelList.add(
                buildSearchItem(
                        R.id.search_sort_tabs_menu_id,
                        "Sort into groups",
                        R.drawable.ic_filter_list_24dp));
"""
at = text.index("        if (shouldShowSelectTabsItem()) modelList.add(buildSelectTabsItem());\n", text.index("    private void populateOverviewModeMenu("))
text = text[:at] + sort + text[at:]
page = open(os.environ["SCRIPT_DIR"] + "/src/menu/page_menu.inc").read()
old = "        if (isSubmenusEnabled(mContext)) {\n            populatePageModeMenuWithSubmenus("
assert text.count(old) == 1
text = text.replace(old, old.replace("populatePageModeMenuWithSubmenus", "populateSearchMenu"))
build = page + """    private ListItem buildSearchItem(int id, String title, int icon) {
        PropertyModel model =
                AppMenuItemUtils.buildModelForStandardMenuItem(
                        mContext,
                        getAppMenuItemTheme(),
                        id,
                        R.string.menu_settings,
                        shouldShowIconBeforeItem() ? icon : Resources.ID_NULL,
                        isMenuIconAtStart());
        model.set(AppMenuItemProperties.TITLE, title);
        model.set(AppMenuItemProperties.TITLE_CONDENSED, title);
        return new ListItem(AppMenuHandler.AppMenuItemType.STANDARD, model);
    }

"""
at = text.index("    private ListItem buildSettingsItem() {")
text = text[:at] + build + text[at:]
open(path, "w").write(text)
PY
T=chrome/android/java/src/org/chromium/chrome/browser/ChromeTabbedActivity.java
change $T 's|^        } else if (id == R.id.extensions_menu_menu_id) {|        } else if (id == R.id.search_site_menu_id) {\n            ExtensionsToolbarCoordinator puzzle =\n                    getToolbarManager() == null\n                            ? null\n                            : getToolbarManager().getExtensionsToolbarCoordinator();\n            org.chromium.chrome.browser.search_app.SearchSite.show(\n                    this,\n                    currentTab,\n                    puzzle == null ? null : puzzle::showExtensionsMenu,\n                    () -> onMenuOrKeyboardAction(R.id.info_menu_id, false, null, null));\n        } else if (id == R.id.search_sort_tabs_menu_id) {\n            org.chromium.chrome.browser.search_app.SearchTabs.sortNow(this, getCurrentTabModel());\n&|'
change $T 's|^                org.chromium.chrome.browser.search_app.SearchUpdates.checkDaily(this);|&\n                org.chromium.chrome.browser.tabmodel.TabModelUtils.runOnTabStateInitialized(\n                        getTabModelSelector(),\n                        selector -> org.chromium.chrome.browser.search_app.SearchTabs.sortOnStart(selector.getModel(false)));|'
# A page can be dark on its own, without turning that on for every page.
change chrome/browser/ui/android/night_mode/java/src/org/chromium/chrome/browser/night_mode/WebContentsDarkModeController.java '/public boolean getEnabledState(/,/^        }/s|if (!isGlobalUserSettingsEnabled(browserContextHandle)) {|if (url.isEmpty() \&\& !isGlobalUserSettingsEnabled(browserContextHandle)) {|'

# ---- Links ----
N=chrome/browser/chrome_content_browser_client_navigation_throttles.cc
change $N 's|^#include "chrome/browser/chrome_content_browser_client_navigation_throttles.h"|&\n\n#include "chrome/browser/profiles/profile.h"\n#include "chrome/browser/search_app_clean_links.inc"|'
change $N '/^void CreateAndAddChromeThrottlesForNavigation(/,/^}/s|^  DSEPrewarmNavigationThrottle::MaybeCreateAndAdd(registry);|  if (handle.IsInPrimaryMainFrame()) {\n    registry.AddThrottle(\n        std::make_unique<search_app::CleanLinksThrottle>(registry));\n  }\n\n&|'
C=chrome/android/java/src/org/chromium/chrome/browser/contextmenu/ChromeContextMenuPopulator.java
change $C '/R.id.contextmenu_copy_link_address) {/,/LINK_URL/s|mParams.getUnfilteredLinkUrl().getSpec(),|org.chromium.chrome.browser.search_app.SearchLinks.clean(\n                                            mParams.getUnfilteredLinkUrl().getSpec()),|'
change $C '/R.id.contextmenu_share_link) {/,/.build();/s|mParams.getUrl().getSpec())|org.chromium.chrome.browser.search_app.SearchLinks.clean(\n                                            mParams.getUrl().getSpec()))|'
change $C 's|linkGroup.add(createListItem(Item.OPEN_IN_EPHEMERAL_TAB));|linkGroup.add(0, createListItem(Item.OPEN_IN_EPHEMERAL_TAB));|'
H=chrome/android/java/src/org/chromium/chrome/browser/contextmenu/ContextMenuHelper.java
change $H '/^    private void showContextMenu($/,/^    }/s|^        displayContextMenu(activity, topContentOffsetPx);|        if (org.chromium.chrome.browser.search_app.SearchLinks.peeks(activity, params)) {\n            mCurrentPopulator.onItemSelected(\n                    org.chromium.chrome.R.id.contextmenu_open_in_ephemeral_tab);\n            mOnMenuClosed.run();\n            return;\n        }\n&|'
# A peek opens all the way at once.
change chrome/browser/ui/android/ephemeraltab/java/src/org/chromium/chrome/browser/ephemeraltab/EphemeralTabCoordinator.java 's|^                                        mPeeked = true;|&\n                                        org.chromium.base.ThreadUtils.postOnUiThread(\n                                                () -> mBottomSheetController.expandSheet());|'
X=chrome/android/java/src/org/chromium/chrome/browser/externalnav/ExternalNavigationDelegateImpl.java
change $X 's|^        return !OpenInAppUtils.isOpenInAppAvailable()$|        // Apps open sites in a custom tab to sign you in, and need the answer back.\n        if (!mTab.isCustomTab()\n                \&\& UrlUtilities.isHttpOrHttps(url)\n                \&\& !TwaValidator.isTwaInstalledForUrl(url, resolveInfoSupplier)) {\n            return org.chromium.chrome.browser.search_app.SearchLinks.mayOpenApp(\n                    url, resolveInfoSupplier.get(), getWindowAndroid(), getWebContents());\n        }\n&|'
# The pinned sites go under the search box.
change chrome/android/java/res/layout/new_tab_page_layout.xml '/<!-- Composeplate \/ "AI Mode" -->/i\
    <FrameLayout\
        android:tag="search_pins"\
        android:layout_width="match_parent"\
        android:layout_height="wrap_content"\
        android:layout_marginTop="16dp"\
        android:layout_marginHorizontal="16dp"\
        android:visibility="gone" />\
'
change chrome/android/java/src/org/chromium/chrome/browser/share/ShareDelegateImpl.java '/static String getUrlToShare(/,/^    }/s|return visibleUrl.getSpec();|return org.chromium.chrome.browser.search_app.SearchLinks.clean(visibleUrl.getSpec());|'
change chrome/browser/ui/android/strings/android_chrome_strings.grd '/IDS_CONTEXTMENU_OPEN_IN_EPHEMERAL_TAB"/,/<\/message>/s|Preview page|Peek|'
# The engine can already put a picture behind the start page. It's off by default, with a lot of asking.
change components/segmentation_platform/public/features.cc 's|(kNewTabPageCustomizationV2, base::FEATURE_DISABLED_BY_DEFAULT)|(kNewTabPageCustomizationV2, base::FEATURE_ENABLED_BY_DEFAULT)|'
F=chrome/browser/flags/android/java/src/org/chromium/chrome/browser/flags/ChromeFeatureList.java
change $F 's|newCachedFlag(NEW_TAB_PAGE_CUSTOMIZATION_V2, false)|newCachedFlag(NEW_TAB_PAGE_CUSTOMIZATION_V2, true)|'
change $F 's|NEW_TAB_PAGE_CUSTOMIZATION_V2, "show_tip_bottom_sheet", true|NEW_TAB_PAGE_CUSTOMIZATION_V2, "show_tip_bottom_sheet", false|'

# ---- Settings and the menu ----
cp $SCRIPT_DIR/src/res/xml/*.xml chrome/android/java/res/xml/
change chrome/android/chrome_java_resources.gni 's|^  "java/res/xml/main_preferences.xml",|&\n  "java/res/xml/search_blocking.xml",\n  "java/res/xml/search_links.xml",\n  "java/res/xml/search_shortcuts.xml",\n  "java/res/xml/search_start.xml",|'
python3 $SCRIPT_DIR/ci/settings.py
# The engine has rows with icons in cards, and a menu with submenus, ready but not turned on.
change chrome/browser/flags/android/chrome_feature_list.cc 's/^BASE_FEATURE(\(kSettingsIaReorganization\|kSubmenusInAppMenu\), base::FEATURE_DISABLED_BY_DEFAULT);/BASE_FEATURE(\1, base::FEATURE_ENABLED_BY_DEFAULT);/'
change chrome/android/java/src/org/chromium/chrome/browser/settings/MainSettings.java 's|^        getListView().setItemAnimator(null);|&\n        if (savedInstanceState == null \&\& getParentFragmentManager().getBackStackEntryCount() == 0) {\n            org.chromium.chrome.browser.search_app.SearchMotion.enter(getListView());\n        }|'
# Rows of the menu come in one after the other, also when you open a submenu.
A=chrome/browser/ui/android/appmenu/internal/java/src/org/chromium/chrome/browser/ui/appmenu/AppMenu.java
python3 - <<PY
path = "$A"
text = open(path).read()
def change(old, new):
    global text
    assert text.count(old) == 1, old
    text = text.replace(old, new)
change("        mMenuItemEnterAnimator.start();\n", """        mMenuItemEnterAnimator.start();
        enter(list);
""")
change("    private int calculateMenuHeight() {\n", open("$SCRIPT_DIR/src/menu/enter.inc").read() + "    private int calculateMenuHeight() {\n")
change("        mHeightAnimator.start();\n", """        mHeightAnimator.start();
        ViewGroup list = mListView;
        if (list == null) return;
        // The new rows aren't there until the list has been laid out again.
        list.getViewTreeObserver()
                .addOnPreDrawListener(
                        new ViewTreeObserver.OnPreDrawListener() {
                            @Override
                            public boolean onPreDraw() {
                                list.getViewTreeObserver().removeOnPreDrawListener(this);
                                enter(list);
                                return true;
                            }
                        });
""")
if "import android.view.ViewTreeObserver;" not in text:
    change("import android.view.ViewGroup;\n", "import android.view.ViewGroup;\nimport android.view.ViewTreeObserver;\n")
open(path, "w").write(text)
PY

# ---- The look ----
cp $SCRIPT_DIR/src/res/anim/*.xml chrome/android/java/res/anim/
change chrome/android/chrome_java_resources.gni 's|^  "java/res/anim/activity_open_enter.xml",|&\n  "java/res/anim/search_side_in.xml",\n  "java/res/anim/search_side_out.xml",|'
python3 $SCRIPT_DIR/ci/look.py
