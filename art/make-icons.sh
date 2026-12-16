#!/usr/bin/env bash
# Regenerates the launcher icon foreground and the Play Store icon from
# art/hourglass.svg (public domain hourglass drawing). Needs ImageMagick 7.
# Run from the project root: art/make-icons.sh
set -euo pipefail

SVG=art/hourglass.svg
RES=app/src/main/res
BLUE='#1565C0'   # @color/colorPrimary, the adaptive icon background
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT

# High-resolution render, trimmed to the drawing.
magick -density 600 -background none "$SVG" -trim +repage "$tmp/art.png"

# Adaptive icon foreground: 108dp canvas, of which launchers show the middle
# 72dp (often as a circle). The drawing is 225/432 of the canvas tall, which
# keeps its corners inside that circle.
for spec in mdpi:108 hdpi:162 xhdpi:216 xxhdpi:324 xxxhdpi:432; do
    dpi=${spec%%:*}; size=${spec##*:}
    art=$(( size * 225 / 432 ))
    mkdir -p "$RES/mipmap-$dpi"
    magick "$tmp/art.png" -resize "${art}x${art}" -gravity center -background none \
        -extent "${size}x${size}" -strip "PNG32:$RES/mipmap-$dpi/ic_launcher_foreground.png"
done

# Play Store icon: 512x512, full-bleed square (Play rounds the corners).
magick -size 512x512 "xc:$BLUE" \( "$tmp/art.png" -resize 360x360 \) -gravity center \
    -composite -strip PNG32:play-store/icon-512.png

# Play Store feature graphic: 1024x500, hourglass on the left, name and
# tagline on the right as one vertically centred block.
# Noto Sans (SIL Open Font License).
FONT_DIR=/usr/share/fonts/google-noto
magick -background none \
    \( -fill white -font "$FONT_DIR/NotoSans-Bold.ttf" -pointsize 68 \
        -interline-spacing -12 label:'Screen Time\nOverlay' \) \
    \( -size 1x28 xc:none \) \
    \( -interline-spacing 0 -size 520x -fill '#DCE8F8' -font "$FONT_DIR/NotoSans-Regular.ttf" -pointsize 30 \
        caption:"See how long you've used the app in front of you today, right on top of it." \) \
    -gravity west -append "$tmp/text.png"
magick -size 1024x500 "xc:$BLUE" \
    \( "$tmp/art.png" -resize x380 \) -gravity west -geometry +90+0 -composite \
    "$tmp/text.png" -gravity west -geometry +420+0 -composite \
    -strip PNG24:play-store/feature-graphic.png
