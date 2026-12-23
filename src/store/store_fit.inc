// Mosey: makes the Chrome Web Store fit a phone, adds a button to Firefox's add-on pages, and answers
// cookie banners if you've asked for that.
// Included by chrome/browser/android/tab_android.cc.
//
// Built in, not an extension: Chromium keeps every extension away from the store's pages, so that a bad one
// can't press Add for you, and that stays as it is.

#include "base/functional/callback_helpers.h"
#include "base/strings/strcat.h"
#include "base/strings/string_util.h"
#include "base/strings/utf_string_conversions.h"
#include "chrome/browser/profiles/profile.h"
#include "chrome/common/chrome_isolated_world_ids.h"
#include "components/prefs/pref_service.h"
#include "content/public/browser/browser_context.h"
#include "content/public/browser/navigation_handle.h"
#include "content/public/browser/page.h"

namespace search_app {

inline constexpr char kStoreFitScript[] = R"STOREJS(
@@SCRIPT@@
)STOREJS";

inline constexpr char kAddonsScript[] = R"ADDONSJS(
@@ADDONS@@
)ADDONSJS";

inline constexpr char kCookieScript[] = R"CONSENTJS(
@@COOKIES@@
)CONSENTJS";

inline constexpr char kAmpScript[] = R"AMPJS(
@@AMP@@
)AMPJS";

// Banners sometimes live in a frame of their own. Every other frame, adverts above all, goes without.
inline bool MayHoldCookieBanner(content::RenderFrameHost* frame) {
  if (frame->IsInPrimaryMainFrame()) {
    return true;
  }
  const std::string url = base::ToLowerASCII(frame->GetLastCommittedURL().spec());
  for (std::string_view word : {"consent", "cookie", "privacy", "cmp", "gdpr", "sp_message",
                                "message_id", "trustarc", "usercentrics", "didomi"}) {
    if (url.contains(word)) {
      return true;
    }
  }
  return false;
}

class StoreFit : public content::WebContentsObserver,
                 public content::WebContentsUserData<StoreFit> {
 public:
  ~StoreFit() override;

  void DidFinishNavigation(content::NavigationHandle* handle) override;
  void DOMContentLoaded(content::RenderFrameHost* frame) override;

 private:
  explicit StoreFit(content::WebContents* contents);
  friend class content::WebContentsUserData<StoreFit>;
  WEB_CONTENTS_USER_DATA_KEY_DECL();

  bool was_store_ = false;
};

StoreFit::StoreFit(content::WebContents* contents)
    : content::WebContentsObserver(contents),
      content::WebContentsUserData<StoreFit>(*contents) {}

StoreFit::~StoreFit() = default;

void StoreFit::DidFinishNavigation(content::NavigationHandle* handle) {
  if (!handle->IsInPrimaryMainFrame() || !handle->HasCommitted() ||
      handle->IsSameDocument()) {
    return;
  }
  const bool store = handle->GetURL().host() == "chromewebstore.google.com";
  // The page's width depends on this, see WebContentsImpl.
  if (store || was_store_) {
    web_contents()->OnWebPreferencesChanged();
  }
  was_store_ = store;
}

void StoreFit::DOMContentLoaded(content::RenderFrameHost* frame) {
  const GURL& url = frame->GetLastCommittedURL();
  if (!url.SchemeIsHTTPOrHTTPS() || !frame->GetPage().IsPrimary()) {
    return;
  }
  std::string script;
  if (url.SchemeIs("https") && url.host() == "chromewebstore.google.com") {
    script = frame->IsInPrimaryMainFrame() ? kStoreFitScript : "";
  } else if (url.SchemeIs("https") && url.host() == "addons.mozilla.org") {
    if (frame->IsInPrimaryMainFrame() &&
        !web_contents()->GetBrowserContext()->IsOffTheRecord()) {
      script = kAddonsScript;
    }
  } else {
    const PrefService* prefs =
        Profile::FromBrowserContext(web_contents()->GetBrowserContext())->GetPrefs();
    if (frame->IsInPrimaryMainFrame() && prefs->GetBoolean("search.skip_amp")) {
      script = kAmpScript;
    }
    const int answer = prefs->GetInteger("search.cookie_banners");
    if ((answer == 1 || answer == 2) && MayHoldCookieBanner(frame)) {
      base::StrAppend(&script, {";window.searchCookies='", answer == 1 ? "optOut" : "optIn", "';",
                             kCookieScript});
    }
  }
  if (!script.empty()) {
    frame->ExecuteJavaScriptInIsolatedWorld(base::UTF8ToUTF16(script), base::NullCallback(),
                                            ISOLATED_WORLD_ID_CHROME_INTERNAL);
  }
}

WEB_CONTENTS_USER_DATA_KEY_IMPL(StoreFit);

}  // namespace search_app
