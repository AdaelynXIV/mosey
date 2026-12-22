# Search for Android, on Chromium

An unofficial Android port of [Search](https://github.com/driceroland/Search), built on Chromium so that it scrolls as smoothly as Chrome and runs desktop extensions.

It stands on two projects:

- [Titanium Browser](https://github.com/jqssun/android-titanium-browser) by jqssun, which brings extensions to phones. `titanium.sh`, `extensions/`, `args.gn` and `.gclient` come from there, with small changes.
- [Vanadium](https://github.com/GrapheneOS/Vanadium) by GrapheneOS, whose privacy and security patches are fetched during the build.

`search.sh` holds what makes it Search. `versions.sh` holds the Chromium version.

## Building

Push to the `build` branch. GitHub compiles it over several jobs, because one job may only run for six hours. Each job saves its compiled files, and the next one carries on from there. The APK is attached to the finished run.

## Licence

GPL-2.0, as Titanium is. See [LICENSE](LICENSE). Chromium has its own licences.
