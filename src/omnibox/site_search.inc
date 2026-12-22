// Search: "yt cats" searches YouTube for cats, and typing part of a page's name offers to open it.
// Included by components/omnibox/browser/builtin_provider.cc.

#include <string_view>
#include <vector>

#include "base/strings/escape.h"
#include "base/strings/string_split.h"

namespace search_app {

struct Site {
  std::string_view name;
  std::string_view host;
  // Goes before the words. All of these put the words at the end.
  std::string_view url;
  std::string_view short_name;
};

// The same list Search for Windows starts with.
constexpr Site kSites[] = {
    {"Google", "google.com", "https://www.google.com/search?q=", "google"},
    {"Reddit", "reddit.com", "https://www.reddit.com/search/?q=", "reddit"},
    {"YouTube", "youtube.com", "https://www.youtube.com/results?search_query=", "yt"},
    {"X", "x.com", "https://x.com/search?q=", "twitter"},
    {"ChatGPT", "chatgpt.com", "https://chatgpt.com/?q=", "gpt"},
    {"Claude", "claude.ai", "https://claude.ai/new?q=", "claude"},
    {"Perplexity", "perplexity.ai", "https://www.perplexity.ai/search?q=", "perplexity"},
    {"Wikipedia", "wikipedia.org", "https://en.wikipedia.org/w/index.php?search=", "wiki"},
    {"GitHub", "github.com", "https://github.com/search?q=", "gh"},
    {"Stack Overflow", "stackoverflow.com", "https://stackoverflow.com/search?q=", "so"},
    {"MDN", "developer.mozilla.org", "https://developer.mozilla.org/search?q=", "mdn"},
    {"Amazon", "amazon.com", "https://www.amazon.com/s?k=", "amazon"},
    {"Google Maps", "google.com/maps", "https://www.google.com/maps?q=", "maps"},
    {"IMDb", "imdb.com", "https://www.imdb.com/find/?q=", "imdb"},
    {"Spotify", "open.spotify.com", "https://open.spotify.com/search/", "spotify"},
};

struct Page {
  std::string_view name;
  std::string_view url;
};

constexpr Page kPages[] = {
    {"Bookmarks", "chrome-native://bookmarks/"},
    {"Downloads", "chrome-native://downloads/"},
    {"Extensions", "chrome://extensions/"},
    {"History", "chrome://history/"},
};

// "so" is also an English word, so only a full name, host or short name counts, never the start of one.
inline const Site* FindSite(std::string_view word) {
  for (const Site& site : kSites) {
    std::string name = base::ToLowerASCII(site.name);
    base::RemoveChars(name, " ", &name);
    if (word == name || word == site.host || word == site.short_name) {
      return &site;
    }
  }
  return nullptr;
}

inline AutocompleteMatch MakeMatch(AutocompleteProvider* provider,
                                   int relevance,
                                   const std::string& url,
                                   std::string_view title,
                                   std::string_view detail) {
  AutocompleteMatch match(provider, relevance, false,
                          omnibox::AutocompleteMatchType::kNavsuggest);
  match.suggest_type = omnibox::TYPE_NAVIGATION;
  match.destination_url = GURL(url);
  match.contents = base::UTF8ToUTF16(detail);
  match.contents_class.emplace_back(0, ACMatchClassification::URL);
  match.description = base::UTF8ToUTF16(title);
  match.description_class.emplace_back(0, ACMatchClassification::NONE);
  return match;
}

inline void AddMatches(AutocompleteProvider* provider,
                       const AutocompleteInput& input,
                       std::vector<AutocompleteMatch>* matches) {
  std::string text;
  base::TrimWhitespaceASCII(base::UTF16ToUTF8(input.text()), base::TRIM_ALL,
                            &text);
  const size_t space = text.find(' ');
  if (space != std::string::npos) {
    const Site* site = FindSite(base::ToLowerASCII(text.substr(0, space)));
    std::string words;
    base::TrimWhitespaceASCII(text.substr(space + 1), base::TRIM_ALL, &words);
    if (!site || words.empty()) {
      return;
    }
    // Spotify takes the words as part of the path, where a plus stays a plus.
    const bool plus = !site->url.ends_with('/');
    AutocompleteMatch match = MakeMatch(
        provider, 1500,
        base::StrCat({site->url, base::EscapeQueryParamValue(words, plus)}),
        base::StrCat({"Search ", site->name, " for ", words}), site->host);
    // Beats the ordinary search, so Enter goes there.
    match.fill_into_edit = input.text();
    match.allowed_to_be_default_match = true;
    matches->push_back(std::move(match));
    return;
  }

  if (text.size() < 3) {
    return;
  }
  for (const Page& page : kPages) {
    if (base::StartsWith(page.name, text,
                         base::CompareCase::INSENSITIVE_ASCII)) {
      AutocompleteMatch match =
          MakeMatch(provider, 1200, std::string(page.url), page.name, "Open");
      match.fill_into_edit = base::UTF8ToUTF16(page.url);
      matches->push_back(std::move(match));
    }
  }
}

}  // namespace search_app
