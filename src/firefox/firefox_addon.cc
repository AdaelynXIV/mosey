// Search: installs add-ons from addons.mozilla.org. Goes to chrome/browser/download/search_app_firefox_addon.cc.
//
// A Firefox add-on is a zip with a manifest, much like Chrome's. This unpacks it (in the sandbox, like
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
#include "chrome/browser/download/download_crx_util.h"
#include "chrome/browser/profiles/profile.h"
#include "chrome/common/chrome_isolated_world_ids.h"
#include "components/download/public/common/download_item.h"
#include "components/services/unzip/content/unzip_service.h"
#include "components/services/unzip/public/cpp/unzip.h"
#include "components/services/unzip/public/mojom/unzipper.mojom.h"
#include "content/public/browser/download_item_utils.h"
#include "content/public/browser/download_manager.h"
#include "content/public/browser/render_frame_host.h"
#include "content/public/browser/storage_partition.h"
#include "content/public/browser/web_contents.h"
#include "crypto/hash.h"
#include "extensions/browser/crx_installer.h"
#include "extensions/browser/extension_creator.h"
#include "extensions/browser/extension_registry.h"
#include "extensions/browser/install/crx_install_error.h"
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

constexpr char kCompatFile[] = "search-compat.js";
constexpr char kWorkerFile[] = "search-background.js";
constexpr char kPageFile[] = "search-background.html";

struct Packed {
  base::FilePath crx;
  std::u16string error;
};

using Folder = std::unique_ptr<base::ScopedTempDir>;
using Done = base::OnceCallback<void(bool)>;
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
std::u16string FixManifest(const base::FilePath& dir, std::string* id) {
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

// The download may be a content:// address, so work from a copy. `hash` is what Mozilla says the file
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
Packed Pack(Folder folder, const base::FilePath& keys, std::string id) {
  const base::FilePath dir = folder->GetPath().AppendASCII("addon");
  base::DeletePathRecursively(dir.AppendASCII("META-INF"));
  base::DeleteFile(dir.AppendASCII("mozilla-recommendation.json"));

  std::u16string error = FixManifest(dir, &id);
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
      base::BindOnce(&Pack, std::move(folder), KeysOf(profile.get()), id), std::move(done));
}

void OnCopied(base::WeakPtr<Profile> profile,
              const std::string& id,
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
               base::BindOnce(&OnUnzipped, profile, id, std::move(done), std::move(folder)));
}

// Turns the file, which this deletes, into one the installer takes.
void Convert(Profile* profile,
             const base::FilePath& file,
             const std::string& hash,
             const std::string& id,
             PackedCallback done) {
  base::ThreadPool::PostTaskAndReplyWithResult(
      FROM_HERE, {base::MayBlock(), base::TaskPriority::USER_VISIBLE},
      base::BindOnce(&CopyIn, file, hash),
      base::BindOnce(&OnCopied, profile->GetWeakPtr(), id, std::move(done)));
}

void Discard(const Packed& packed) {
  if (!packed.crx.empty()) {
    base::ThreadPool::PostTask(FROM_HERE, {base::MayBlock()},
                               base::GetDeleteFileCallback(packed.crx));
  }
}

download::DownloadItem* Find(Profile* profile, const std::string& guid) {
  return profile ? profile->GetDownloadManager()->GetDownloadByGuid(guid) : nullptr;
}

// Puts a line on the add-on's page, see addons.js.
void Say(download::DownloadItem* item, std::u16string_view words) {
  content::WebContents* contents =
      item ? content::DownloadItemUtils::GetWebContents(item) : nullptr;
  if (!contents || !FromMozilla(contents->GetPrimaryMainFrame()->GetLastCommittedURL())) {
    return;
  }
  contents->GetPrimaryMainFrame()->ExecuteJavaScriptInIsolatedWorld(
      base::UTF8ToUTF16(
          base::StrCat({"dispatchEvent(new CustomEvent('search-addon', {detail: ",
                        base::GetQuotedJSONString(words), "}))"})),
      base::NullCallback(), ISOLATED_WORLD_ID_CHROME_INTERNAL);
}

void OnInstalled(base::WeakPtr<Profile> profile,
                 const std::string& guid,
                 scoped_refptr<extensions::CrxInstaller> installer,
                 Done done,
                 const std::optional<extensions::CrxInstallError>& error) {
  std::u16string words = u"Added. You'll find it under the puzzle piece.";
  if (error) {
    words = error->message().empty() ? u"It wasn't added." : error->message();
  }
  Say(Find(profile.get(), guid), words);
  std::move(done).Run(installer->did_handle_successfully());
}

void OnPacked(base::WeakPtr<Profile> profile,
              const std::string& guid,
              Done done,
              Packed packed) {
  download::DownloadItem* item = Find(profile.get(), guid);
  if (!item || !packed.error.empty()) {
    Say(item, packed.error);
    Discard(packed);
    std::move(done).Run(false);
    return;
  }
  scoped_refptr<extensions::CrxInstaller> installer =
      download_crx_util::CreateCrxInstaller(profile.get(), *item);
  installer->set_off_store_install_allow_reason(
      extensions::CrxInstaller::OffStoreInstallAllowedBecausePref);
  installer->AddInstallerCallback(
      base::BindOnce(&OnInstalled, profile, guid, installer, std::move(done)));
  installer->InstallCrx(packed.crx);
}

// ---- Updates ----

network::mojom::URLLoaderFactory* Network(Profile* profile) {
  return profile->GetDefaultStoragePartition()->GetURLLoaderFactoryForBrowserProcess().get();
}

std::unique_ptr<network::SimpleURLLoader> Ask(const GURL& url) {
  constexpr net::NetworkTrafficAnnotationTag kWhy =
      net::DefineNetworkTrafficAnnotation("search_firefox_addon_update", R"(
        semantics {
          sender: "Search"
          description: "Looks for newer versions of add-ons from addons.mozilla.org."
          trigger: "Now and then, if you have added any."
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

struct Installed {
  std::string id;     // The engine's id for it.
  std::string guid;   // Mozilla's.
  std::string shown;  // The version, the way Mozilla writes it.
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
  installer->InstallCrx(packed.crx);
}

void OnUpdateFetched(base::WeakPtr<Profile> profile,
                     const Installed& addon,
                     const std::string& hash,
                     std::unique_ptr<network::SimpleURLLoader> loader,
                     base::FilePath file) {
  if (file.empty()) {
    return;
  }
  if (!profile) {
    base::ThreadPool::PostTask(FROM_HERE, {base::MayBlock()},
                               base::GetDeleteFileCallback(file));
    return;
  }
  Convert(profile.get(), file, hash, addon.guid,
          base::BindOnce(&OnUpdatePacked, profile, addon));
}

void OnAnswer(base::WeakPtr<Profile> profile,
              const Installed& addon,
              std::unique_ptr<network::SimpleURLLoader> loader,
              std::optional<std::string> body) {
  const extensions::Extension* extension = Get(profile.get(), addon.id);
  if (!extension || !body) {
    return;
  }
  const std::optional<base::DictValue> answer =
      base::JSONReader::ReadDict(*body, base::JSON_PARSE_RFC);
  if (!answer) {
    return;
  }
  const std::string* version = answer->FindStringByDottedPath("current_version.version");
  const std::string* address = answer->FindStringByDottedPath("current_version.file.url");
  const std::string* hash = answer->FindStringByDottedPath("current_version.file.hash");
  if (!version || !address || !hash || !hash->starts_with("sha256:") ||
      *version == addon.shown ||
      base::Version(FixVersion(*version)).CompareTo(extension->version()) < 0) {
    return;
  }
  const GURL url(*address);
  if (!FromMozilla(url)) {
    return;
  }
  std::unique_ptr<network::SimpleURLLoader> next = Ask(url);
  network::SimpleURLLoader* file = next.get();
  file->DownloadToTempFile(
      Network(profile.get()),
      base::BindOnce(&OnUpdateFetched, profile, addon, *hash, std::move(next)),
      /*max_body_size=*/int64_t{200} * 1024 * 1024);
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
    std::unique_ptr<network::SimpleURLLoader> loader = Ask(
        GURL(base::StrCat({"https://addons.mozilla.org/api/v5/addons/addon/",
                           base::EscapeAllExceptUnreserved(addon.guid), "/"})));
    network::SimpleURLLoader* question = loader.get();
    question->DownloadToString(
        Network(profile.get()),
        base::BindOnce(&OnAnswer, profile, addon, std::move(loader)),
        network::SimpleURLLoader::kMaxBoundedStringDownloadSize);
  }
}

}  // namespace

bool IsFirefoxAddon(const download::DownloadItem& item) {
  return item.GetOriginalUrl().host() == "addons.mozilla.org" &&
         item.GetOriginalUrl().path().ends_with(".xpi") &&
         std::ranges::all_of(item.GetUrlChain(), &FromMozilla);
}

void InstallFirefoxAddon(Profile* profile, download::DownloadItem* item, Done done) {
  // addons.js puts the id after the #.
  Convert(profile, item->GetFullPath(), std::string(),
          base::UnescapeBinaryURLComponent(item->GetOriginalUrl().ref()),
          base::BindOnce(&OnPacked, profile->GetWeakPtr(), item->GetGuid(), std::move(done)));
}

void UpdateFirefoxAddons(Profile* profile, bool now) {
  std::vector<Installed> addons;
  for (const auto& extension :
       extensions::ExtensionRegistry::Get(profile)->GenerateInstalledExtensionsSet()) {
    const std::string* guid = extension->manifest()->FindStringPath(kIdKey);
    const std::string* shown = extension->manifest()->FindStringPath("version_name");
    if (guid && !guid->empty()) {
      addons.push_back({extension->id(), *guid, shown ? *shown : std::string(), now});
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
