// Search: installs and updates add-ons from addons.mozilla.org.
// Goes to chrome/browser/download/search_app_firefox_addon.h.

#ifndef CHROME_BROWSER_DOWNLOAD_SEARCH_APP_FIREFOX_ADDON_H_
#define CHROME_BROWSER_DOWNLOAD_SEARCH_APP_FIREFOX_ADDON_H_

class GURL;
class Profile;

namespace content {
class BrowserContext;
class WebContents;
}  // namespace content

namespace extensions {
class Extension;
}

namespace search_app {

// Called when a page is about to download `url`. If that's an add-on on Mozilla's site, this takes over
// and gives true: it gets the add-on out of sight and shows the usual question about what it may do.
bool AddFirefoxAddon(Profile* profile, content::WebContents* contents, const GURL& url);

// Whether the extension was added that way.
bool IsFirefoxAddon(content::BrowserContext* context, const extensions::Extension& extension);

// Looks for newer versions of the add-ons you added this way, and puts them in. Without `now` it does
// that at most twice a day.
void UpdateFirefoxAddons(Profile* profile, bool now);

}  // namespace search_app

#endif  // CHROME_BROWSER_DOWNLOAD_SEARCH_APP_FIREFOX_ADDON_H_
