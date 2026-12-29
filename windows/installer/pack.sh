#!/bin/bash
# Makes OnAir-Setup.exe (Git Bash on Windows). VERSION_NAME and VERSION_CODE come from outside; the libraries lie in windows/beside.
set -eo pipefail; cd "$(dirname "$0")/.."
(cd ../beside-src && sha256sum -c SHA256SUMS && diff SHA256SUMS ../windows/libraries.sha256); mkdir -p beside/common; cp -r ../beside-src/models ../beside-src/native beside/common/
./gradlew --no-daemon createDistributable 2>&1 | grep -v "^w:" | tail -40
app=build/compose/binaries/main/app/OnAir; test -f $app/OnAir.exe; mkdir -p "$app/licenses" && cp installer/licenses/* "$app/licenses/"; cp beside/common/native/ANGLE-LICENSE.txt "$app/licenses/ANGLE.txt"
iscc="/c/Program Files (x86)/Inno Setup 6/ISCC.exe"; [ -f "$iscc" ] || choco install innosetup -y --no-progress | tail -3
"$iscc" //Qp "//DVersion=$VERSION_NAME" "//DSource=$(cygpath -wa $app)" "//DOut=$(cygpath -wa build)" installer/OnAir.iss
ls -la build/OnAir-Setup.exe; du -sm $app/* ; ls -laS $app/app | head -30
