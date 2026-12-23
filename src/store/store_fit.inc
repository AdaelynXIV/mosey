// Search: makes the Chrome Web Store fit a phone, and adds a button to Firefox's add-on pages.
// Included by chrome/browser/android/tab_android.cc.
//
// Built in, not an extension: Chromium keeps every extension away from the store's pages, so that a bad one
// can't press Add for you, and that stays as it is.

#include "base/functional/callback_helpers.h"
#include "base/strings/utf_string_conversions.h"
#include "chrome/common/chrome_isolated_world_ids.h"
#include "content/public/browser/browser_context.h"
#include "content/public/browser/navigation_handle.h"

namespace search_app {

inline constexpr char kStoreFitScript[] = R"STOREJS(
@@SCRIPT@@
)STOREJS";

inline constexpr char kAddonsScript[] = R"ADDONSJS(
@@ADDONS@@
)ADDONSJS";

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
  if (!frame->IsInPrimaryMainFrame() || !url.SchemeIs("https")) {
    return;
  }
  const char* script = nullptr;
  if (url.host() == "chromewebstore.google.com") {
    script = kStoreFitScript;
  } else if (url.host() == "addons.mozilla.org" &&
             !web_contents()->GetBrowserContext()->IsOffTheRecord()) {
    script = kAddonsScript;
  }
  if (script) {
    frame->ExecuteJavaScriptInIsolatedWorld(
        base::UTF8ToUTF16(std::string(script)), base::NullCallback(),
        ISOLATED_WORLD_ID_CHROME_INTERNAL);
  }
}

WEB_CONTENTS_USER_DATA_KEY_IMPL(StoreFit);

}  // namespace search_app
