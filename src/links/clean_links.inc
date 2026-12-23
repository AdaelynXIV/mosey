// Mosey: takes the tracking out of addresses before they load. Included by
// chrome/browser/chrome_content_browser_client_navigation_throttles.cc.

#include <string>
#include <string_view>
#include <vector>

#include "base/functional/bind.h"
#include "base/strings/escape.h"
#include "base/strings/strcat.h"
#include "base/strings/string_split.h"
#include "base/strings/string_util.h"
#include "base/task/sequenced_task_runner.h"
#include "components/prefs/pref_service.h"
#include "content/public/browser/navigation_handle.h"
#include "content/public/browser/navigation_throttle.h"
#include "content/public/browser/reload_type.h"
#include "content/public/browser/page_navigator.h"
#include "content/public/browser/web_contents.h"
#include "ui/base/page_transition_types.h"
#include "url/gurl.h"

namespace search_app {

struct Tracker {
  std::string_view site;  // Empty for every site.
  std::string_view name;
};

inline constexpr Tracker kTrackers[] = {
@@TRACKERS@@
};

inline bool IsOn(std::string_view host, std::string_view site) {
  return host == site || (host.ends_with(site) && host.size() > site.size() &&
                          host[host.size() - site.size() - 1] == '.');
}

inline bool IsTracker(std::string_view host, std::string_view name) {
  for (const Tracker& tracker : kTrackers) {
    if (!tracker.site.empty() && !IsOn(host, tracker.site)) {
      continue;
    }
    std::string_view wanted = tracker.name;
    if (wanted.ends_with('*')) {
      wanted.remove_suffix(1);
      if (name.starts_with(wanted)) {
        return true;
      }
    } else if (name == wanted) {
      return true;
    }
  }
  return false;
}

// The value of a part of the address, or nothing.
inline std::string Part(const GURL& url, std::string_view wanted) {
  for (std::string_view part : base::SplitStringPiece(url.query(), "&", base::KEEP_WHITESPACE,
                                                      base::SPLIT_WANT_NONEMPTY)) {
    const size_t equals = part.find('=');
    if (equals != std::string_view::npos && part.substr(0, equals) == wanted) {
      return base::UnescapeBinaryURLComponent(part.substr(equals + 1));
    }
  }
  return std::string();
}

// Pages that only pass you on, and remember that they did.
inline GURL SkipRedirect(const GURL& url) {
  const std::string_view host = url.host();
  const std::string_view path = url.path();
  std::string target;
  if (path == "/url" && (host.starts_with("www.google.") || host.starts_with("google."))) {
    target = Part(url, "q").empty() ? Part(url, "url") : Part(url, "q");
  } else if ((host == "l.facebook.com" || host == "lm.facebook.com") && path == "/l.php") {
    target = Part(url, "u");
  } else if (host == "l.instagram.com") {
    target = Part(url, "u");
  } else if (host == "out.reddit.com") {
    target = Part(url, "url");
  } else if (IsOn(host, "youtube.com") && path == "/redirect") {
    target = Part(url, "q");
  }
  const GURL next(target);
  return next.is_valid() && next.SchemeIsHTTPOrHTTPS() ? next : url;
}

// Google and others keep copies of AMP pages. This gives the address of the site's own.
inline GURL SkipAmpCopy(const GURL& url) {
  const std::string_view host = url.host();
  std::string_view path = url.path();
  if (((host.starts_with("www.google.") || host == "www.bing.com") && path.starts_with("/amp/"))) {
    path.remove_prefix(5);
  } else if (IsOn(host, "cdn.ampproject.org") &&
             (path.starts_with("/c/") || path.starts_with("/v/"))) {
    path.remove_prefix(3);
  } else {
    return url;
  }
  const bool secure = path.starts_with("s/");
  if (secure) {
    path.remove_prefix(2);
  }
  const GURL next(base::StrCat({secure ? "https://" : "http://", path, url.has_query() ? "?" : "",
                                url.query()}));
  return next.is_valid() && next.host().contains('.') ? next : url;
}

inline GURL RemoveTrackers(const GURL& url) {
  if (!url.has_query()) {
    return url;
  }
  std::vector<std::string_view> kept;
  bool removed = false;
  for (std::string_view part : base::SplitStringPiece(url.query(), "&", base::KEEP_WHITESPACE,
                                                      base::SPLIT_WANT_ALL)) {
    if (IsTracker(url.host(), part.substr(0, part.find('=')))) {
      removed = true;
    } else {
      kept.push_back(part);
    }
  }
  if (!removed) {
    return url;
  }
  const std::string query = base::JoinString(kept, "&");
  GURL::Replacements change;
  if (query.empty()) {
    change.ClearQuery();
  } else {
    change.SetQueryStr(query);
  }
  return url.ReplaceComponents(change);
}

inline GURL CleanLink(GURL url, bool trackers, bool amp) {
  // One of these can hide behind another.
  for (int i = 0; i < 4; i++) {
    GURL next = trackers ? RemoveTrackers(SkipRedirect(url)) : url;
    if (amp) {
      next = SkipAmpCopy(next);
    }
    if (next == url) {
      break;
    }
    url = next;
  }
  return url;
}

class CleanLinksThrottle : public content::NavigationThrottle {
 public:
  explicit CleanLinksThrottle(content::NavigationThrottleRegistry& registry)
      : content::NavigationThrottle(registry) {}

  ThrottleCheckResult WillStartRequest() override;
  const char* GetNameForLogging() override;
};

// Only what you opened. What a site redirects to is left alone, or it could send you round in circles.
content::NavigationThrottle::ThrottleCheckResult CleanLinksThrottle::WillStartRequest() {
  content::NavigationHandle* handle = navigation_handle();
  content::WebContents* contents = handle->GetWebContents();
  if (!handle->IsInPrimaryMainFrame() || handle->IsPost() ||
      !handle->GetURL().SchemeIsHTTPOrHTTPS() ||
      handle->GetReloadType() != content::ReloadType::NONE ||
      (handle->GetPageTransition() & ui::PAGE_TRANSITION_FORWARD_BACK)) {
    return PROCEED;
  }
  const PrefService* prefs =
      Profile::FromBrowserContext(contents->GetBrowserContext())->GetPrefs();
  const GURL clean = CleanLink(handle->GetURL(), prefs->GetBoolean("search.clean_links"),
                               prefs->GetBoolean("search.skip_amp"));
  if (clean == handle->GetURL()) {
    return PROCEED;
  }
  content::OpenURLParams params = content::OpenURLParams::FromNavigationHandle(handle);
  params.url = clean;
  base::SequencedTaskRunner::GetCurrentDefault()->PostTask(
      FROM_HERE, base::BindOnce(
                     [](base::WeakPtr<content::WebContents> contents,
                        const content::OpenURLParams& params) {
                       if (contents) {
                         contents->OpenURL(params, /*navigation_handle_callback=*/{});
                       }
                     },
                     contents->GetWeakPtr(), std::move(params)));
  return CANCEL_AND_IGNORE;
}

const char* CleanLinksThrottle::GetNameForLogging() {
  return "CleanLinksThrottle";
}

}  // namespace search_app
