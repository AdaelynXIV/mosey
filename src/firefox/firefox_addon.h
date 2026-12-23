// Search: installs add-ons from addons.mozilla.org. Goes to chrome/browser/download/search_app_firefox_addon.h.

#ifndef CHROME_BROWSER_DOWNLOAD_SEARCH_APP_FIREFOX_ADDON_H_
#define CHROME_BROWSER_DOWNLOAD_SEARCH_APP_FIREFOX_ADDON_H_

#include "base/functional/callback_forward.h"

class Profile;

namespace download {
class DownloadItem;
}

namespace search_app {

// Whether this is an add-on that came straight from Mozilla's own site.
bool IsFirefoxAddon(const download::DownloadItem& item);

// Repacks the add-on for this engine and shows the usual question about what it may do.
// `done` gets true if it was added.
void InstallFirefoxAddon(Profile* profile,
                         download::DownloadItem* item,
                         base::OnceCallback<void(bool)> done);

}  // namespace search_app

#endif  // CHROME_BROWSER_DOWNLOAD_SEARCH_APP_FIREFOX_ADDON_H_
