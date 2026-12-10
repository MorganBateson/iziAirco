#!/usr/bin/env bash
# Experimental AAB path. Do not distribute until validated and compliance gate passed.
set -euo pipefail
cd "$(dirname "$0")/.."
: "${ANDROID_JAR:?Android platform jar required}"
: "${ANDROID_BUILD_TOOLS:?Android build tools required}"
: "${BUNDLETOOL_JAR:?Provide a trusted, verified bundletool jar}"
output="${1:-out/iziAirco-unsigned.aab}"
bash build.sh --unsigned out/bundle-compile.apk
mkdir -p out/bundle-module/manifest out/bundle-module/dex
rm -rf out/bundle-module
mkdir -p out/bundle-module/manifest out/bundle-module/dex
"$ANDROID_BUILD_TOOLS/aapt2" link --proto-format -A assets -I "$ANDROID_JAR" --manifest AndroidManifest.xml --custom-package nl.iziairco -o out/bundle-proto.apk out/resources.zip
python3 - <<'PY'
import zipfile
from pathlib import Path
root=Path("out/bundle-module")
with zipfile.ZipFile("out/bundle-proto.apk") as z:
    for info in z.infolist():
        if info.is_dir(): continue
        name=info.filename
        if name=="AndroidManifest.xml": name="manifest/AndroidManifest.xml"
        elif name=="resources.pb" or name.startswith(("res/","assets/")): pass
        else: raise RuntimeError("Unexpected proto resource: "+name)
        p=root/name
        p.parent.mkdir(parents=True,exist_ok=True)
        p.write_bytes(z.read(info))
(root/"dex/classes.dex").write_bytes(Path("out/dex/classes.dex").read_bytes())
with zipfile.ZipFile("out/bundle-base.zip","w",zipfile.ZIP_DEFLATED) as z:
    for p in sorted(root.rglob("*")):
        if p.is_file(): z.write(p,p.relative_to(root).as_posix())
PY
mkdir -p "$(dirname "$output")"
rm -f "$output"
java -jar "$BUNDLETOOL_JAR" build-bundle --modules=out/bundle-base.zip --output="$output"
java -jar "$BUNDLETOOL_JAR" validate --bundle="$output"
printf 'Unsigned experimental bundle: %s\n' "$output"
