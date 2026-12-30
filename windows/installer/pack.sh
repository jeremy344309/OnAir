#!/bin/bash
# Makes OnAir-Setup.exe, or with TRIAL=true OnAir-TEST-Setup.exe (Git Bash on Windows). VERSION_NAME and VERSION_CODE come from outside; the libraries lie in windows/beside.
set -eo pipefail; cd "$(dirname "$0")/.."
(cd ../beside-src && sha256sum -c SHA256SUMS && diff SHA256SUMS ../windows/libraries.sha256); mkdir -p beside/common; cp -r ../beside-src/models ../beside-src/native beside/common/; cp src/main/native/*.dll beside/common/native/
./gradlew --no-daemon createDistributable 2>&1 | grep -v "^w:" | tail -40
app=build/compose/binaries/main/app/OnAir; test -f $app/OnAir.exe
# Java's own classes, ready to use: the app starts faster, and after its first closing (start.jsa) faster still.
cp "$JAVA_HOME/bin/java.exe" $app/runtime/bin/; $app/runtime/bin/java -Xshare:dump | tail -2; rm $app/runtime/bin/java.exe; ls -la $app/runtime/bin/server/
# Started and closed once here, so that also the first start at home is a quick one.
export ONAIR_EXE="$(cygpath -wa $app/OnAir.exe)"; APPDATA="$(cygpath -w "$(mktemp -d)")" LOCALAPPDATA="$(cygpath -w "$(mktemp -d)")" powershell -NoProfile -Command '
  Start-Process $env:ONAIR_EXE; for ($i = 0; $i -lt 90; $i++) { Start-Sleep 1; $p = Get-Process OnAir -ErrorAction SilentlyContinue | Where-Object { $_.MainWindowHandle -ne 0 }; if ($p) { break } }
  Start-Sleep 20; $p.CloseMainWindow(); $p.WaitForExit(90000); Start-Sleep 2; Get-Process OnAir -ErrorAction SilentlyContinue | Stop-Process -Force; exit 0'
ls -la $app/app/start.jsa || echo "no start.jsa"
mkdir -p "$app/licenses" && cp installer/licenses/* "$app/licenses/"; cp beside/common/native/ANGLE-LICENSE.txt "$app/licenses/ANGLE.txt"
iscc="/c/Program Files (x86)/Inno Setup 6/ISCC.exe"; [ -f "$iscc" ] || choco install innosetup -y --no-progress | tail -3
"$iscc" //Qp "//DVersion=$VERSION_NAME" "//DSource=$(cygpath -wa $app)" "//DOut=$(cygpath -wa build)" $([ "$TRIAL" = true ] && echo //DTrial=1) installer/OnAir.iss
ls -la build/OnAir-*Setup.exe; du -sm $app/* ; ls -laS $app/app | head -30
# The app's own signature, which an installed OnAir asks for before it takes an update: made with the same key as the phone's file.
if [ -n "$KEYSTORE_FILE" ] && [ "$TRIAL" != true ]; then
  sha=$(sha256sum build/OnAir-Setup.exe | cut -c1-64); printf 'OnAir-Setup\n%s\n%s\n' "$VERSION_CODE" "$sha" > build/say.txt; t=$(mktemp -d); trap 'rm -rf "$t"' EXIT
  keytool -importkeystore -noprompt -srckeystore "$(cygpath -w "$KEYSTORE_FILE")" -srcstorepass:env KEYSTORE_PASSWORD -srcalias "$KEY_ALIAS" -srckeypass:env KEY_PASSWORD -destkeystore "$(cygpath -w "$t/k.p12")" -deststoretype PKCS12 -deststorepass:env KEYSTORE_PASSWORD -destkeypass:env KEYSTORE_PASSWORD >/dev/null 2>&1
  openssl pkcs12 -in "$t/k.p12" -passin env:KEYSTORE_PASSWORD -nodes -nocerts -out "$t/k.pem" 2>/dev/null; { echo "$VERSION_CODE"; openssl dgst -sha256 -sign "$t/k.pem" build/say.txt | base64 -w0; echo; } > build/OnAir-Setup.exe.sig
  # Checked right here with the certificate inside the app.
  openssl x509 -inform der -in src/main/resources/signing.cer -pubkey -noout > "$t/pub.pem"; tail -1 build/OnAir-Setup.exe.sig | base64 -d > "$t/s"; openssl dgst -sha256 -verify "$t/pub.pem" -signature "$t/s" build/say.txt
fi
