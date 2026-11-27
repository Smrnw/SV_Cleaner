#!/usr/bin/env bash
# Usage: tools/shot.sh <name> — screenshot of the TV into shots/<name>.png
cd "/d/SV_Cleaner" || exit 1
mkdir -p shots
export ANDROID_SERIAL=${ANDROID_SERIAL:-10.10.10.95:5555}
"/d/SV Launcher/.toolchain/sdk/platform-tools/adb.exe" exec-out screencap -p > "shots/$1.raw"
python -I -c "import sys;d=open(sys.argv[1],'rb').read();i=d.find(b'\x89PNG');open(sys.argv[2],'wb').write(d[i:])" "shots/$1.raw" "shots/$1.png"
rm -f "shots/$1.raw"
