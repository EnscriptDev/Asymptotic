#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
export CARGO_TARGET_DIR="$PWD/target"
cargo build --release --locked --bins
bridge/gradlew -p bridge --no-daemon build

contents=dist/Asymptotic.app/Contents
icons=target/Asymptotic.iconset
mkdir -p "$contents/MacOS" "$contents/Resources" "$icons"
cargo run --locked --release --example icons -- "$icons"
iconutil -c icns "$icons" -o "$contents/Resources/Asymptotic.icns"
cp target/release/asymptotic "$contents/MacOS/"
cp LICENSE "$contents/Resources/"
cp target/release/survey bridge/build/libs/asymptotic-0.1.0.jar LICENSE dist/
cat > "$contents/Info.plist" <<'PLIST'
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
  <key>CFBundleExecutable</key><string>asymptotic</string>
  <key>CFBundleIdentifier</key><string>dev.enscript.asymptotic</string>
  <key>CFBundleName</key><string>Asymptotic</string>
  <key>CFBundleIconFile</key><string>Asymptotic.icns</string>
  <key>CFBundlePackageType</key><string>APPL</string>
  <key>CFBundleVersion</key><string>1</string>
  <key>CFBundleShortVersionString</key><string>0.1.0</string>
  <key>NSHighResolutionCapable</key><true/>
</dict>
</plist>
PLIST
plutil -lint "$contents/Info.plist"
codesign --force --sign - dist/Asymptotic.app
codesign --verify --strict dist/Asymptotic.app
