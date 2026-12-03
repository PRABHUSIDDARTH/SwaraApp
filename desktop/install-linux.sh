#!/bin/sh
# Rebuild Swara desktop and (re)install it for the current user.
set -eu

ROOT=$(dirname "$(dirname "$(readlink -f "$0")")")
APP=$HOME/.local/opt/Swara
DESKTOP=$HOME/.local/share/applications/swara.desktop
TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT

cd "$ROOT"
sh ./gradlew :desktop:installDist -q

# Only the bundled runtime is used; jpackage's native launcher crashes on exit.
jpackage --type app-image --name Swara \
    --input desktop/build/install/desktop/lib --main-jar desktop.jar \
    --main-class com.psthetech.swara.desktop.SwaraDesktop \
    --icon app/src/main/ic_launcher-playstore.png \
    --jlink-options "--strip-debug --no-man-pages --no-header-files" \
    --add-modules java.se,jdk.accessibility,jdk.charsets,jdk.crypto.ec,jdk.httpserver,jdk.net,jdk.security.auth,jdk.unsupported,jdk.zipfs \
    --dest "$TMP"

cat > "$TMP/Swara/swara.sh" <<'RUN'
#!/bin/sh
APP=$(dirname "$(readlink -f "$0")")
exec "$APP/lib/runtime/bin/java" -cp "$APP/lib/app/*" com.psthetech.swara.desktop.SwaraDesktop "$@"
RUN
chmod +x "$TMP/Swara/swara.sh"

mkdir -p "$HOME/.local/opt" "$HOME/.local/bin" "$(dirname "$DESKTOP")"
# Replace the old install only after the new one has been built.
rm -rf "$APP.new"
cp -a "$TMP/Swara" "$APP.new"
rm -rf "$APP"
mv "$APP.new" "$APP"
ln -sfn "$APP/swara.sh" "$HOME/.local/bin/swara"

cat > "$DESKTOP" <<ENTRY
[Desktop Entry]
Type=Application
Name=Swara
Comment=Swara music player
Exec="$APP/swara.sh"
Icon=$APP/lib/Swara.png
Terminal=false
Categories=AudioVideo;Audio;Player;
StartupWMClass=com-psthetech-swara-desktop-SwaraDesktop
ENTRY
update-desktop-database "$(dirname "$DESKTOP")" 2>/dev/null || true

echo "Swara installed in $APP. Restart it if it is already open."
