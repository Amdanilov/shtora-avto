#!/usr/bin/env bash
# Сборка без Gradle. Нужны пакеты Debian/Ubuntu:
#   default-jdk-headless aapt apksigner zipalign dalvik-exchange libandroid-23-java python3 zip unzip
# Ключ подписи и пароль в репозитории не хранятся:
#   KEYSTORE=/путь/к/ключу.jks KEYSTORE_PASS=пароль ./build.sh
# Если ключа нет, он будет создан с указанным паролем.
set -euo pipefail
cd "$(dirname "$0")"
: "${KEYSTORE_PASS:?Задайте пароль ключа в переменной KEYSTORE_PASS}"
export KEYSTORE_PASS
KEYSTORE="$(realpath -m "${KEYSTORE:-keystore.jks}")"
J="${ANDROID_JAR:-/usr/lib/android-sdk/platforms/android-23/android.jar}"
rm -rf out; mkdir -p out/c
javac -nowarn -encoding UTF-8 -source 8 -target 8 -bootclasspath "$J" -d out/c src/ru/shtora/avto/*.java
dalvik-exchange --dex --min-sdk-version=23 --output=out/classes.dex out/c
aapt package -f -0 arsc -M AndroidManifest.xml -S res -A assets -I "$J" -F out/a.apk
cd out; unzip -qo a.apk AndroidManifest.xml
# В android.jar 23 ещё нет usesPermissionFlags (neverForLocation).
# В манифесте вместо него стоит numStars, здесь подставляется настоящий номер атрибута.
python3 - <<'P'
import struct
b=bytearray(open('AndroidManifest.xml','rb').read()); o=struct.pack('<I',0x01010144); n=b.count(o); print('patched',n); assert n==1
i=b.index(o); b[i:i+4]=struct.pack('<I',0x01010644); open('AndroidManifest.xml','wb').write(b)
P
zip -q a.apk AndroidManifest.xml classes.dex
zipalign -f 4 a.apk b.apk
[ -f "$KEYSTORE" ] || keytool -genkeypair -keystore "$KEYSTORE" -storepass:env KEYSTORE_PASS -alias a -keyalg RSA -keysize 2048 -validity 10000 -dname CN=Shtora
apksigner sign --ks "$KEYSTORE" --ks-pass env:KEYSTORE_PASS --out shtora_avto.apk b.apk
apksigner verify shtora_avto.apk
rm -f a.apk b.apk
echo "Готово: out/shtora_avto.apk"
