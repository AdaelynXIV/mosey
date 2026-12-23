<img src="res/icon.svg" width="96" alt="">

# Mosey

An Android browser based on Chromium, with support for desktop extensions.

- Chrome and Firefox extensions
- Ad and tracker blocking
- Background video
- Cookie banners answered for you
- Themes, including black for AMOLED screens
- Address bar shortcuts, such as `yt cats`
- Settings for each site, and tabs sorted into groups

[Download the latest APK](https://github.com/AdaelynXIV/mosey/releases/latest). It needs a 64-bit ARM phone and updates itself after that.

## Building

Push to the `build` branch and GitHub Actions builds and releases it. The Chromium version and release number are in `versions.sh`. Mosey's own changes are in `search.sh` and `src`.

## Credits

Extension support comes from [Titanium Browser](https://github.com/jqssun/android-titanium-browser), and many of the privacy and security patches from [Vanadium](https://github.com/GrapheneOS/Vanadium). Cookie banners use DuckDuckGo's [autoconsent](https://github.com/duckduckgo/autoconsent), and ad blocking uses [EasyList](https://easylist.to). The first version was a port of [Search](https://github.com/driceroland/Search).

## Licence

[GPL-2.0](LICENSE)
