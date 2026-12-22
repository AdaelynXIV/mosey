#!/bin/bash
# What makes this Search. Runs in chromium/src after titanium.sh.
set -e

# Every step checks that it changed something, so a new Chromium version can't drop one silently.
change() { # file, sed expression
    local before=$(sha1sum < "$1")
    sed -i "$2" "$1"
    [ "$before" != "$(sha1sum < "$1")" ] || { echo "search.sh: nothing changed in $1 for: $2" >&2; exit 1; }
}

RES=chrome/android/java/res_titanium_base

# ---- Name ----
change $RES/values/channel_constants.xml 's|Titanium search|Search|;s|Titanium|Search|'
grep -rlZ --include=*.grd --include=*.grdp --include=*.xtb -w Titanium chrome components ui titanium | xargs -0 sed -i 's/\bTitanium\b/Search/g'

# ---- Icon ----
cp $SCRIPT_DIR/res/drawable/themed_app_icon.xml $RES/drawable/themed_app_icon.xml
draw() { # file, plate
    local w=$(identify -format %w "$1")
    sed "s|<!--plate-->|$2|" $SCRIPT_DIR/res/mark.svg | rsvg-convert -w $w -h $w -o "$1" -
}
for f in $(find $RES -name 'layered_app_icon.png'); do draw $f ''; done
for f in $(find $RES -name 'layered_app_icon_background.png'); do
    w=$(identify -format %w $f); echo '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1 1"><rect width="1" height="1" fill="#fff"/></svg>' | rsvg-convert -w $w -h $w -o $f -
done
for f in $(find $RES -name 'app_icon.png'); do
    w=$(identify -format %w $f)
    sed 's|viewBox="0 0 108 108"|viewBox="18 18 72 72"|;s|<!--plate-->|<circle cx="54" cy="54" r="34" fill="#fff"/>|' $SCRIPT_DIR/res/mark.svg | rsvg-convert -w $w -h $w -o $f -
done

# ---- Address bar at the bottom ----
BAR=chrome/browser/ui/android/toolbar/java/src/org/chromium/chrome/browser/toolbar/settings/AddressBarPreference.java
change $BAR '/int DEFAULT_POSITION_AND_SOURCE =$/{n;s|TOP_SETTINGS|BOTTOM_SETTINGS|}'
