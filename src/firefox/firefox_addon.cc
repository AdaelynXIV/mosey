// Search: installs add-ons from addons.mozilla.org. Goes to chrome/browser/download/search_app_firefox_addon.cc.
//
// A Firefox add-on is a zip with a manifest, much like Chrome's. This fetches it, unpacks it (in the sandbox, like
// Chromium does), puts the manifest into words this engine knows, packs it again and hands it to the
// normal installer, which asks you before anything is added.
//
// Updates go the same way, without asking. The engine turns off an add-on whose update wants to do more
// than you agreed to, as it does with any other extension.

#include "chrome/browser/download/search_app_firefox_addon.h"

#include <algorithm>
#include <memory>
#include <optional>
#include <string>
#include <string_view>
#include <utility>
#include <vector>

#include "base/files/file_path.h"
#include "base/files/file.h"
#include "base/files/file_util.h"
#include "base/files/scoped_temp_dir.h"
#include "base/functional/bind.h"
#include "base/functional/callback_helpers.h"
#include "base/json/json_reader.h"
#include "base/json/json_writer.h"
#include "base/json/string_escape.h"
#include "base/memory/scoped_refptr.h"
#include "base/memory/weak_ptr.h"
#include "base/strings/escape.h"
#include "base/strings/strcat.h"
#include "base/strings/string_number_conversions.h"
#include "base/strings/string_split.h"
#include "base/strings/string_util.h"
#include "base/strings/utf_string_conversions.h"
#include "base/task/thread_pool.h"
#include "base/time/time.h"
#include "base/values.h"
#include "base/version.h"
#include "chrome/browser/extensions/extension_install_prompt.h"
#include "chrome/browser/profiles/profile.h"
#include "chrome/common/chrome_isolated_world_ids.h"
#include "components/services/unzip/content/unzip_service.h"
#include "components/services/unzip/public/cpp/unzip.h"
#include "components/services/unzip/public/mojom/unzipper.mojom.h"
#include "content/public/browser/browser_context.h"
#include "content/public/browser/render_frame_host.h"
#include "content/public/browser/storage_partition.h"
#include "content/public/browser/web_contents.h"
#include "crypto/hash.h"
#include "extensions/browser/crx_installer.h"
#include "extensions/browser/extension_creator.h"
#include "extensions/browser/extension_prefs.h"
#include "extensions/browser/extension_registry.h"
#include "extensions/browser/install/crx_install_error.h"
#include "extensions/browser/install_prompt_data.h"
#include "extensions/common/extension.h"
#include "extensions/common/extension_set.h"
#include "extensions/common/manifest.h"
#include "net/traffic_annotation/network_traffic_annotation.h"
#include "services/network/public/cpp/resource_request.h"
#include "services/network/public/cpp/shared_url_loader_factory.h"
#include "services/network/public/cpp/simple_url_loader.h"
#include "services/network/public/mojom/fetch_api.mojom-shared.h"
#include "url/gurl.h"

namespace search_app {

namespace {

constexpr char kCompatScript[] = R"COMPATJS(
@@COMPAT@@
)COMPATJS";

// In the manifest of everything added this way: Mozilla's id for it, to look for updates with.
constexpr char kIdKey[] = "search_firefox_id";

// Which way of repacking made it. Raise the number, and everything made the old way is made again the
// next time Search looks for updates.
constexpr char kFormatKey[] = "search_format";
constexpr int kFormat = 2;

// Kept by the engine, out of reach of the extension: this came from Mozilla, through here.
constexpr char kFromMozillaPref[] = "search_from_mozilla";

constexpr char kIconFile[] = "search-icon.png";

constexpr char kCompatFile[] = "search-compat.js";
constexpr char kWorkerFile[] = "search-background.js";
constexpr char kPageFile[] = "search-background.html";

// What Mozilla says about an add-on.
struct Addon {
  std::string guid;
  std::string version;
  GURL file;
  std::string hash;
  GURL icon;
};

struct Packed {
  base::FilePath crx;
  std::u16string error;
};

using Folder = std::unique_ptr<base::ScopedTempDir>;
using PackedCallback = base::OnceCallback<void(Packed)>;

bool FromMozilla(const GURL& url) {
  return url.SchemeIs("https") && (url.host() == "addons.mozilla.org" ||
                                   url.host() == "addons.cdn.mozilla.net");
}

// "/icons/a.png" and "./icons/a.png" both mean "icons/a.png".
std::string Tidy(std::string_view path) {
  if (path.starts_with("./")) {
    path.remove_prefix(2);
  }
  while (path.starts_with("/")) {
    path.remove_prefix(1);
  }
  return std::string(path);
}

// The installer turns down the whole extension over one icon it can't read, and it can't read SVG.
bool IconWorks(const base::FilePath& dir, const base::Value& value) {
  if (!value.is_string()) {
    return false;
  }
  const base::FilePath path = base::FilePath::FromUTF8Unsafe(Tidy(value.GetString()));
  if (path.empty() || path.IsAbsolute() || path.ReferencesParent()) {
    return false;
  }
  constexpr std::string_view kKinds[] = {".png", ".jpg",  ".jpeg",
                                         ".gif", ".webp", ".ico"};
  return std::ranges::any_of(kKinds,
                             [&](std::string_view kind) {
                               return path.MatchesExtension(kind);
                             }) &&
         base::PathExists(dir.Append(path));
}

void FixIcons(const base::FilePath& dir, base::DictValue& holder, std::string_view key) {
  base::Value* icons = holder.Find(key);
  if (!icons) {
    return;
  }
  if (base::DictValue* sizes = icons->GetIfDict()) {
    sizes->EraseIf([&](const auto& pair) { return !IconWorks(dir, pair.second); });
    if (sizes->empty()) {
      holder.Remove(key);
    }
  } else if (!IconWorks(dir, *icons)) {
    holder.Remove(key);
  }
}

// Up to four numbers, none above 65535.
std::string FixVersion(const std::string& version) {
  std::vector<std::string> parts;
  for (std::string_view part : base::SplitStringPiece(version, ".", base::TRIM_WHITESPACE,
                                                      base::SPLIT_WANT_ALL)) {
    const size_t digits = part.find_first_not_of("0123456789");
    if (parts.size() == 4) {
      break;
    }
    int number = 0;
    if (!base::StringToInt(part.substr(0, digits), &number)) {
      // Nothing to read, or a number too big to hold.
      number = digits == 0 || part.empty() ? 0 : 65535;
    }
    parts.push_back(base::NumberToString(std::clamp(number, 0, 65535)));
  }
  const std::string fixed = base::JoinString(parts, ".");
  return fixed.find_first_not_of("0.") == std::string::npos ? "0.0.1" : fixed;
}

void FixPatterns(base::DictValue& holder, std::string_view key) {
  if (base::ListValue* patterns = holder.FindList(key)) {
    patterns->EraseIf([](const base::Value& pattern) {
      if (!pattern.is_string()) {
        return true;
      }
      const std::string& text = pattern.GetString();
      return text != "<all_urls>" && !text.starts_with("*://") &&
             !text.starts_with("http://") && !text.starts_with("https://") &&
             !text.starts_with("file://");
    });
  }
}

// Gives the background scripts a form this engine runs. False if there isn't one.
bool FixBackground(const base::FilePath& dir, base::DictValue& manifest, int format) {
  base::DictValue* background = manifest.FindDict("background");
  if (!background) {
    manifest.Remove("background");
    return true;
  }
  background->Remove("preferred_environment");

  const std::string* type = background->FindString("type");
  const bool module = type && *type == "module";
  std::vector<std::string> scripts;
  if (const base::ListValue* list = background->FindList("scripts")) {
    for (const base::Value& script : *list) {
      if (script.is_string()) {
        scripts.push_back(Tidy(script.GetString()));
      }
    }
  }
  if (!scripts.empty() && !base::WriteFile(dir.AppendASCII(kCompatFile), kCompatScript)) {
    return false;
  }

  if (format >= 3) {
    background->Remove("persistent");
    background->Remove("page");
    background->Remove("scripts");
    if (background->FindString("service_worker")) {
      return true;
    }
    if (scripts.empty()) {
      return false;
    }
    scripts.insert(scripts.begin(), kCompatFile);
    std::string worker;
    for (const std::string& script : scripts) {
      const std::string path = base::GetQuotedJSONString(base::StrCat({"/", script}));
      base::StrAppend(&worker, {module ? "import " : "importScripts(", path,
                                module ? ";\n" : ");\n"});
    }
    background->Set("service_worker", kWorkerFile);
    return base::WriteFile(dir.AppendASCII(kWorkerFile), worker);
  }

  background->Remove("service_worker");
  background->Remove("type");
  // One that can go to sleep isn't allowed to look at web requests, and Firefox lets it.
  background->Set("persistent", true);
  if (scripts.empty()) {
    return true;
  }
  background->Remove("page");
  if (!module) {
    base::ListValue list;
    list.Append(kCompatFile);
    for (const std::string& script : scripts) {
      list.Append(script);
    }
    background->Set("scripts", std::move(list));
    return true;
  }
  std::string page = base::StrCat({"<!doctype html><meta charset=\"utf-8\"><script src=\"/",
                                   kCompatFile, "\"></script>\n"});
  for (const std::string& script : scripts) {
    base::StrAppend(&page, {"<script type=\"module\" src=\"/", base::EscapeForHTML(script),
                            "\"></script>\n"});
  }
  background->Remove("scripts");
  background->Set("page", kPageFile);
  return base::WriteFile(dir.AppendASCII(kPageFile), page);
}

// Returns what went wrong, or nothing. `id` is the add-on's own name for itself.
// `icon` is the picture from Mozilla's site, for add-ons whose own can't be used.
std::u16string FixManifest(const base::FilePath& dir, const std::string& icon, std::string* id) {
  const base::FilePath file = dir.AppendASCII("manifest.json");
  std::string text;
  if (!base::ReadFileToString(file, &text)) {
    return u"This add-on is too old for Search.";
  }
  if (text.starts_with("\xEF\xBB\xBF")) {
    text.erase(0, 3);
  }
  std::optional<base::DictValue> read =
      base::JSONReader::ReadDict(text, base::JSON_PARSE_CHROMIUM_EXTENSIONS);
  if (!read) {
    return u"Search can't read this add-on.";
  }
  base::DictValue& manifest = *read;
  if (manifest.Find("theme") || manifest.Find("langpack_id") || manifest.Find("dictionaries")) {
    return u"Search can add extensions from Firefox, but not themes or languages.";
  }

  for (const char* key : {"applications", "browser_specific_settings"}) {
    const std::string* own =
        manifest.FindStringByDottedPath(base::StrCat({key, ".gecko.id"}));
    if (own && !own->empty()) {
      *id = *own;
    }
  }
  if (id->empty()) {
    const std::string* name = manifest.FindString("name");
    *id = name ? *name : "add-on";
  }
  manifest.Set(kIdKey, *id);
  manifest.Set(kFormatKey, kFormat);

  const int format = manifest.FindInt("manifest_version").value_or(2);
  manifest.Set("manifest_version", format);
  for (const char* key :
       {"applications", "browser_specific_settings", "sidebar_action", "author", "developer",
        "chrome_settings_overrides", "protocol_handlers", "minimum_chrome_version", "update_url",
        "key", "experiment_apis", "theme_experiment", "l10n_resources"}) {
    manifest.Remove(key);
  }
  if (format >= 3 || manifest.Find("browser_action")) {
    manifest.Remove("page_action");
  }

  if (const std::string* version = manifest.FindString("version")) {
    const std::string shown = *version;
    manifest.Set("version", FixVersion(shown));
    manifest.Set("version_name", shown);
  }

  FixIcons(dir, manifest, "icons");
  if (!manifest.Find("icons") && icon.starts_with("\x89PNG") &&
      base::WriteFile(dir.AppendASCII(kIconFile), icon)) {
    manifest.Set("icons", base::DictValue().Set("128", kIconFile));
  }
  for (const char* key : {"action", "browser_action", "page_action"}) {
    if (base::DictValue* action = manifest.FindDict(key)) {
      FixIcons(dir, *action, "default_icon");
    }
  }

  if (base::ListValue* permissions = manifest.FindList("permissions")) {
    // Firefox's own name for the same thing.
    if (permissions->contains("menus") && !permissions->contains("contextMenus")) {
      permissions->Append("contextMenus");
    }
  }

  // Shortcuts are written differently, and one that can't be read stops the whole add-on.
  if (base::DictValue* commands = manifest.FindDict("commands")) {
    commands->Remove("_execute_sidebar_action");
    for (auto [name, command] : *commands) {
      if (base::DictValue* about = command.GetIfDict()) {
        about->Remove("suggested_key");
        if (!about->FindString("description")) {
          about->Set("description", name);
        }
      }
    }
  }

  if (base::ListValue* scripts = manifest.FindList("content_scripts")) {
    for (base::Value& script : *scripts) {
      if (base::DictValue* about = script.GetIfDict()) {
        FixPatterns(*about, "matches");
        FixPatterns(*about, "exclude_matches");
      }
    }
    scripts->EraseIf([](const base::Value& script) {
      const base::ListValue* matches =
          script.is_dict() ? script.GetDict().FindList("matches") : nullptr;
      return !matches || matches->empty();
    });
    if (scripts->empty()) {
      manifest.Remove("content_scripts");
    }
  }

  // Here a page gets a resource or it doesn't, so the part after the site's name has to be "/*".
  if (base::ListValue* resources = manifest.FindList("web_accessible_resources")) {
    for (base::Value& resource : *resources) {
      base::DictValue* about = resource.GetIfDict();
      if (!about) {
        continue;
      }
      FixPatterns(*about, "matches");
      if (base::ListValue* matches = about->FindList("matches")) {
        for (base::Value& match : *matches) {
          const std::string pattern = match.GetString();
          const size_t site = pattern.find("://");
          const size_t path =
              site == std::string::npos ? site : pattern.find('/', site + 3);
          if (path != std::string::npos) {
            match = base::Value(base::StrCat({pattern.substr(0, path), "/*"}));
          }
        }
      }
    }
  }

  if (!FixBackground(dir, manifest, format)) {
    return u"This add-on runs in a way that only Firefox can.";
  }

  const std::optional<std::string> fixed = base::WriteJson(manifest);
  if (!fixed || !base::WriteFile(file, *fixed)) {
    return u"Search couldn't save this add-on. Your phone may be out of space.";
  }
  return std::u16string();
}

// Moves the file into a folder of its own. `hash` is what Mozilla says the file
// should be, or empty. Gives nothing if something is wrong.
Folder CopyIn(const base::FilePath& from, const std::string& hash) {
  auto folder = std::make_unique<base::ScopedTempDir>();
  const bool made = folder->CreateUniqueTempDir();
  const base::FilePath zip =
      made ? folder->GetPath().AppendASCII("addon.zip") : base::FilePath();
  const bool copied = made && base::CopyFile(from, zip);
  base::DeleteFile(from);
  if (!copied || !base::CreateDirectory(folder->GetPath().AppendASCII("addon"))) {
    return nullptr;
  }
  if (!hash.empty()) {
    std::string bytes;
    if (!base::ReadFileToString(zip, &bytes) ||
        base::StrCat({"sha256:", base::HexEncodeLower(crypto::hash::Sha256(bytes))}) != hash) {
      return nullptr;
    }
  }
  return folder;
}

// `id` is Mozilla's id for the add-on, for the ones that don't say it themselves.
Packed Pack(Folder folder, const base::FilePath& keys, const std::string& icon, std::string id) {
  const base::FilePath dir = folder->GetPath().AppendASCII("addon");
  base::DeletePathRecursively(dir.AppendASCII("META-INF"));
  base::DeleteFile(dir.AppendASCII("mozilla-recommendation.json"));

  std::u16string error = FixManifest(dir, icon, &id);
  if (!error.empty()) {
    return {base::FilePath(), std::move(error)};
  }

  // An extension is known by its key. Keeping the key means that adding a newer version replaces the
  // old one and leaves its settings alone.
  const base::FilePath key = keys.AppendASCII(
      base::StrCat({base::HexEncodeLower(crypto::hash::Sha256(id)), ".pem"}));
  base::FilePath crx;
  if (!base::CreateDirectory(keys) || !base::CreateTemporaryFile(&crx)) {
    return {base::FilePath(), u"Search couldn't save this add-on. Your phone may be out of space."};
  }
  const bool known = base::PathExists(key);
  extensions::ExtensionCreator creator;
  if (!creator.Run(dir, crx, known ? key : base::FilePath(), known ? base::FilePath() : key,
                   extensions::ExtensionCreator::kOverwriteCRX)) {
    base::DeleteFile(crx);
    return {base::FilePath(),
            base::StrCat({u"This add-on doesn't work in Search. ", creator.error_message()})};
  }
  return {crx, std::u16string()};
}

base::FilePath KeysOf(Profile* profile) {
  return profile->GetPath().AppendASCII("Firefox Add-on Keys");
}

void OnUnzipped(base::WeakPtr<Profile> profile,
                const std::string& id,
                const std::string& icon,
                PackedCallback done,
                Folder folder,
                bool worked) {
  if (!profile || !worked) {
    base::ThreadPool::PostTask(FROM_HERE, {base::MayBlock()},
                               base::DoNothingWithBoundArgs(std::move(folder)));
    std::move(done).Run({base::FilePath(), u"Search can't open this add-on."});
    return;
  }
  base::ThreadPool::PostTaskAndReplyWithResult(
      FROM_HERE, {base::MayBlock(), base::TaskPriority::USER_VISIBLE},
      base::BindOnce(&Pack, std::move(folder), KeysOf(profile.get()), icon, id),
      std::move(done));
}

void OnCopied(base::WeakPtr<Profile> profile,
              const std::string& id,
              const std::string& icon,
              PackedCallback done,
              Folder folder) {
  if (!profile || !folder) {
    std::move(done).Run({base::FilePath(), u"Search can't open this add-on."});
    return;
  }
  const base::FilePath from = folder->GetPath().AppendASCII("addon.zip");
  const base::FilePath to = folder->GetPath().AppendASCII("addon");
  unzip::Unzip(unzip::LaunchUnzipper(), from, to, unzip::mojom::UnzipOptions::New(),
               unzip::AllContents(), base::DoNothing(),
               base::BindOnce(&OnUnzipped, profile, id, icon, std::move(done),
                              std::move(folder)));
}

// Turns the file, which this deletes, into one the installer takes.
void Convert(Profile* profile,
             const base::FilePath& file,
             const std::string& hash,
             const std::string& id,
             const std::string& icon,
             PackedCallback done) {
  base::ThreadPool::PostTaskAndReplyWithResult(
      FROM_HERE, {base::MayBlock(), base::TaskPriority::USER_VISIBLE},
      base::BindOnce(&CopyIn, file, hash),
      base::BindOnce(&OnCopied, profile->GetWeakPtr(), id, icon, std::move(done)));
}

void Discard(const Packed& packed) {
  if (!packed.crx.empty()) {
    base::ThreadPool::PostTask(FROM_HERE, {base::MayBlock()},
                               base::GetDeleteFileCallback(packed.crx));
  }
}

// ---- Fetching ----

network::mojom::URLLoaderFactory* Network(Profile* profile) {
  return profile->GetDefaultStoragePartition()->GetURLLoaderFactoryForBrowserProcess().get();
}

std::unique_ptr<network::SimpleURLLoader> Ask(const GURL& url) {
  constexpr net::NetworkTrafficAnnotationTag kWhy =
      net::DefineNetworkTrafficAnnotation("search_firefox_addon_update", R"(
        semantics {
          sender: "Search"
          description: "Gets add-ons from addons.mozilla.org, and newer versions of them."
          trigger: "Adding one, and now and then if you have any."
          data: "The add-on's id."
          destination: OTHER
        }
        policy {
          cookies_allowed: NO
          setting: "Remove the add-on."
          policy_exception_justification: "Not implemented."
        })");
  auto request = std::make_unique<network::ResourceRequest>();
  request->url = url;
  request->credentials_mode = network::mojom::CredentialsMode::kOmit;
  return network::SimpleURLLoader::Create(std::move(request), kWhy);
}

std::optional<Addon> ReadAnswer(const std::optional<std::string>& body) {
  const std::optional<base::DictValue> answer =
      body ? base::JSONReader::ReadDict(*body, base::JSON_PARSE_RFC) : std::nullopt;
  if (!answer) {
    return std::nullopt;
  }
  const auto get = [&](std::string_view path) {
    const std::string* text = answer->FindStringByDottedPath(path);
    return text ? *text : std::string();
  };
  Addon addon{get("guid"), get("current_version.version"), GURL(get("current_version.file.url")),
              get("current_version.file.hash"), GURL(get("icons.128"))};
  if (!addon.icon.is_valid()) {
    addon.icon = GURL(get("icon_url"));
  }
  if (addon.guid.empty() || addon.version.empty() || !FromMozilla(addon.file) ||
      !addon.hash.starts_with("sha256:")) {
    return std::nullopt;
  }
  return addon;
}

// Asks Mozilla's site about an add-on. `name` is its id, or the name in its address.
void Look(Profile* profile,
          const std::string& name,
          base::OnceCallback<void(std::optional<Addon>)> done) {
  std::unique_ptr<network::SimpleURLLoader> loader =
      Ask(GURL(base::StrCat({"https://addons.mozilla.org/api/v5/addons/addon/",
                             base::EscapeAllExceptUnreserved(name), "/"})));
  network::SimpleURLLoader* question = loader.get();
  question->DownloadToString(
      Network(profile),
      base::BindOnce(
          [](std::unique_ptr<network::SimpleURLLoader>,
             base::OnceCallback<void(std::optional<Addon>)> next,
             std::optional<std::string> body) { std::move(next).Run(ReadAnswer(body)); },
          std::move(loader), std::move(done)),
      network::SimpleURLLoader::kMaxBoundedStringDownloadSize);
}

void OnFile(base::WeakPtr<Profile> profile,
            const Addon& addon,
            const std::string& icon,
            PackedCallback done,
            std::unique_ptr<network::SimpleURLLoader> loader,
            base::FilePath file) {
  if (!profile || file.empty()) {
    Discard({file, std::u16string()});
    std::move(done).Run({base::FilePath(), u"The download didn't finish. Try again."});
    return;
  }
  Convert(profile.get(), file, addon.hash, addon.guid, icon, std::move(done));
}

void OnIcon(base::WeakPtr<Profile> profile,
            const Addon& addon,
            PackedCallback done,
            std::unique_ptr<network::SimpleURLLoader> before,
            std::optional<std::string> icon) {
  if (!profile) {
    std::move(done).Run({base::FilePath(), u"The download didn't finish. Try again."});
    return;
  }
  std::unique_ptr<network::SimpleURLLoader> loader = Ask(addon.file);
  network::SimpleURLLoader* file = loader.get();
  file->DownloadToTempFile(
      Network(profile.get()),
      base::BindOnce(&OnFile, profile, addon, icon.value_or(std::string()), std::move(done),
                     std::move(loader)),
      /*max_body_size=*/int64_t{200} * 1024 * 1024);
}

// Gets the add-on, out of sight, and repacks it. It does without the icon if that doesn't come.
void Fetch(Profile* profile, const Addon& addon, PackedCallback done) {
  if (!FromMozilla(addon.icon)) {
    OnIcon(profile->GetWeakPtr(), addon, std::move(done), nullptr, std::nullopt);
    return;
  }
  std::unique_ptr<network::SimpleURLLoader> loader = Ask(addon.icon);
  network::SimpleURLLoader* icon = loader.get();
  icon->DownloadToString(Network(profile),
                         base::BindOnce(&OnIcon, profile->GetWeakPtr(), addon, std::move(done),
                                        std::move(loader)),
                         /*max_body_size=*/1024 * 1024);
}

// ---- Adding ----

// Tells the bar on the add-on's page how it went, see addons.js.
void Say(base::WeakPtr<content::WebContents> contents, std::u16string_view words, bool added) {
  if (!contents || !FromMozilla(contents->GetPrimaryMainFrame()->GetLastCommittedURL())) {
    return;
  }
  contents->GetPrimaryMainFrame()->ExecuteJavaScriptInIsolatedWorld(
      base::UTF8ToUTF16(base::StrCat(
          {"dispatchEvent(new CustomEvent('search-addon', {detail: {text: ",
           base::GetQuotedJSONString(words), ", added: ", added ? "true" : "false", "}}))"})),
      base::NullCallback(), ISOLATED_WORLD_ID_CHROME_INTERNAL);
}

void Remember(Profile* profile, const std::string& id) {
  extensions::ExtensionPrefs::Get(profile)->UpdateExtensionPref(id, kFromMozillaPref,
                                                                base::Value(true));
}

void OnInstalled(base::WeakPtr<Profile> profile,
                 base::WeakPtr<content::WebContents> contents,
                 scoped_refptr<extensions::CrxInstaller> installer,
                 const std::optional<extensions::CrxInstallError>& error) {
  if (error) {
    Say(contents, error->message().empty() ? u"It wasn't added." : error->message(), false);
    return;
  }
  if (profile && installer->extension()) {
    Remember(profile.get(), installer->extension()->id());
  }
  Say(contents, u"You'll find it under the puzzle piece.", true);
}

void OnPacked(base::WeakPtr<Profile> profile,
              base::WeakPtr<content::WebContents> contents,
              Packed packed) {
  if (!profile || !contents || !packed.error.empty()) {
    Say(contents, packed.error, false);
    Discard(packed);
    return;
  }
  scoped_refptr<extensions::CrxInstaller> installer = extensions::CrxInstaller::Create(
      profile.get(), std::make_unique<ExtensionInstallPrompt>(
                         contents.get(), std::make_unique<extensions::InstallPromptData>(
                                             extensions::InstallPromptData::UNSET_PROMPT_TYPE)));
  installer->set_error_on_unsupported_requirements(true);
  installer->set_delete_source(true);
  installer->set_off_store_install_allow_reason(
      extensions::CrxInstaller::OffStoreInstallAllowedBecausePref);
  installer->AddInstallerCallback(base::BindOnce(&OnInstalled, profile, contents, installer));
  installer->InstallCrx(packed.crx);
}

void OnLooked(base::WeakPtr<Profile> profile,
              base::WeakPtr<content::WebContents> contents,
              const GURL& tapped,
              std::optional<Addon> addon) {
  if (!profile || !contents) {
    return;
  }
  if (!addon) {
    Say(contents, u"Mozilla's site didn't answer. Try again.", false);
    return;
  }
  if (addon->file != tapped) {
    // An older version, from the add-on's list of versions. What Mozilla said is about the newest.
    addon->file = tapped;
    addon->hash.clear();
  }
  Fetch(profile.get(), *addon, base::BindOnce(&OnPacked, profile, contents));
}

// ---- Updates ----

struct Installed {
  std::string id;     // The engine's id for it.
  std::string guid;   // Mozilla's.
  std::string shown;  // The version, the way Mozilla writes it.
  bool old = false;   // Whether an earlier Search repacked it.
  bool now = false;   // Whether you asked, so don't wait for the add-on to be idle.
};

const extensions::Extension* Get(Profile* profile, const std::string& id) {
  return profile ? extensions::ExtensionRegistry::Get(profile)->GetInstalledExtension(id)
                 : nullptr;
}

void OnUpdatePacked(base::WeakPtr<Profile> profile, const Installed& addon, Packed packed) {
  const extensions::Extension* extension = Get(profile.get(), addon.id);
  if (!extension || !packed.error.empty()) {
    // The version you have stays as it is.
    Discard(packed);
    return;
  }
  scoped_refptr<extensions::CrxInstaller> installer =
      extensions::CrxInstaller::CreateSilent(profile.get());
  installer->set_is_update(true);
  installer->set_expected_id(addon.id);
  installer->set_install_source(extension->location());
  installer->InitializeCreationFlagsForUpdate(extension, extensions::Extension::NO_FLAGS);
  installer->set_off_store_install_allow_reason(
      extensions::CrxInstaller::OffStoreInstallAllowedBecausePref);
  installer->set_delete_source(true);
  installer->set_install_immediately(addon.now);
  installer->AddInstallerCallback(base::BindOnce(
      [](base::WeakPtr<Profile> profile, const std::string& id,
         const std::optional<extensions::CrxInstallError>& error) {
        if (!error && Get(profile.get(), id)) {
          Remember(profile.get(), id);
        }
      },
      profile, addon.id));
  installer->InstallCrx(packed.crx);
}

void OnUpdateLooked(base::WeakPtr<Profile> profile,
                    const Installed& installed,
                    std::optional<Addon> addon) {
  const extensions::Extension* extension = Get(profile.get(), installed.id);
  if (!extension || !addon || (addon->version == installed.shown && !installed.old) ||
      base::Version(FixVersion(addon->version)).CompareTo(extension->version()) < 0) {
    return;
  }
  Fetch(profile.get(), *addon, base::BindOnce(&OnUpdatePacked, profile, installed));
}

// The engine asks every time the app starts, which on a phone is often. Twice a day is plenty.
bool IsDue(const base::FilePath& keys) {
  const base::FilePath mark = keys.AppendASCII("last-check");
  base::File::Info info;
  const base::Time now = base::Time::Now();
  if (base::GetFileInfo(mark, &info) && info.last_modified <= now &&
      now - info.last_modified < base::Hours(12)) {
    return false;
  }
  return base::CreateDirectory(keys) && base::WriteFile(mark, "");
}

void Check(base::WeakPtr<Profile> profile, std::vector<Installed> addons, bool due) {
  if (!profile || !due) {
    return;
  }
  for (const Installed& addon : addons) {
    Look(profile.get(), addon.guid, base::BindOnce(&OnUpdateLooked, profile, addon));
  }
}

}  // namespace

bool AddFirefoxAddon(Profile* profile, content::WebContents* contents, const GURL& url) {
  // Only from Mozilla's own pages, so that no other site can start this.
  if (!contents || profile->IsOffTheRecord() || !FromMozilla(url) ||
      !url.path().ends_with(".xpi") ||
      !FromMozilla(contents->GetPrimaryMainFrame()->GetLastCommittedURL())) {
    return false;
  }
  // addons.js puts the id after the #. Mozilla's own links don't have it, but the page's address does.
  std::string name = base::UnescapeBinaryURLComponent(url.ref());
  if (name.empty()) {
    const std::string page(contents->GetPrimaryMainFrame()->GetLastCommittedURL().path());
    const size_t at = page.find("/addon/");
    if (at == std::string::npos) {
      return false;
    }
    const size_t start = at + 7;
    name = base::UnescapeBinaryURLComponent(
        page.substr(start, page.find('/', start) - start));
  }
  if (name.empty()) {
    return false;
  }
  Look(profile, name,
       base::BindOnce(&OnLooked, profile->GetWeakPtr(), contents->GetWeakPtr(),
                      url.GetWithoutRef()));
  return true;
}

bool IsFirefoxAddon(content::BrowserContext* context, const extensions::Extension& extension) {
  bool from_mozilla = false;
  return extension.location() == extensions::mojom::ManifestLocation::kInternal &&
         extension.manifest()->FindStringPath(kIdKey) &&
         extensions::ExtensionPrefs::Get(context)->ReadPrefAsBoolean(
             extension.id(), kFromMozillaPref, &from_mozilla) &&
         from_mozilla;
}

void UpdateFirefoxAddons(Profile* profile, bool now) {
  std::vector<Installed> addons;
  for (const auto& extension :
       extensions::ExtensionRegistry::Get(profile)->GenerateInstalledExtensionsSet()) {
    const std::string* guid = extension->manifest()->FindStringPath(kIdKey);
    const std::string* shown = extension->manifest()->FindStringPath("version_name");
    if (guid && !guid->empty()) {
      const bool old =
          extension->manifest()->value()->FindInt(kFormatKey).value_or(1) < kFormat;
      addons.push_back({extension->id(), *guid, shown ? *shown : std::string(), old, now});
    }
  }
  if (addons.empty()) {
    return;
  }
  auto check = base::BindOnce(&Check, profile->GetWeakPtr(), std::move(addons));
  if (now) {
    std::move(check).Run(true);
    return;
  }
  base::ThreadPool::PostTaskAndReplyWithResult(
      FROM_HERE, {base::MayBlock(), base::TaskPriority::BEST_EFFORT},
      base::BindOnce(&IsDue, KeysOf(profile)), std::move(check));
}

}  // namespace search_app
