# The Chromium version, and the matching GrapheneOS Vanadium patches, by commit.
export VERSION=159.0.8154.112
export VANADIUM=112d89e35f651ac4d3b46d59cca592cb63f26e75
export EXTENSION_TAG=v0.0.1
# Search's own release number. Its GitHub release is tagged r and this number.
export RELEASE=1

version_lt() {
    [ "$1" != "$2" ] && [ "$(printf '%s\n%s\n' "$1" "$2" | sort -V | head -n1)" = "$1" ]
}
