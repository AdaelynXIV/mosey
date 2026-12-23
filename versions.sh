# The Chromium version, and the matching GrapheneOS Vanadium patches, by commit.
export VERSION=159.0.8154.112
export VANADIUM=112d89e35f651ac4d3b46d59cca592cb63f26e75
# Search's own release number. Its GitHub release is tagged r and this number.
export RELEASE=3

version_lt() {
    [ "$1" != "$2" ] && [ "$(printf '%s\n%s\n' "$1" "$2" | sort -V | head -n1)" = "$1" ]
}
