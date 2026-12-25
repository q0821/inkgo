#!/usr/bin/env bash
# Build GNU Go as a separate GTP executable, not a JNI library. The lib*.so
# name lets Android install it in the read-only executable native library dir.
set -euo pipefail
export LC_ALL=C
root=$(cd "$(dirname "$0")/.." && pwd)
work="$root/app/build/gnugo"
out="$work/jniLibs/arm64-v8a"
ndk=${ANDROID_NDK_HOME:-${ANDROID_HOME:?Set ANDROID_HOME}/ndk/27.1.12297006}
case $(uname -s) in
  Darwin) host=darwin-x86_64 ;;
  Linux) host=linux-x86_64 ;;
  *) echo 'Use macOS or Linux to build GNU Go' >&2; exit 1 ;;
esac
cc="$ndk/toolchains/llvm/prebuilt/$host/bin/aarch64-linux-android26-clang"
test -x "$cc" || { echo "Missing NDK compiler: $cc" >&2; exit 1; }
mkdir -p "$out" "$work/assets"
cd "$work"
archive=gnugo-3.8.tar.gz
if [[ ! -f $archive ]]; then
  curl --fail --location --silent --show-error --proto '=https' --retry 2 \
    "https://ftpmirror.gnu.org/gnugo/$archive" -o "$archive.part"
  mv "$archive.part" "$archive"
fi
echo "da68d7a65f44dcf6ce6e4e630b6f6dd9897249d34425920bfdd4e07ff1866a72  $archive" | shasum -a 256 -c -
src=$(mktemp -d "$work/src.XXXXXXXX")
trap 'rm -rf "$src"' EXIT
tar -xzf "$archive" -C "$src"
cd "$src/gnugo-3.8"
# Ship the complete corresponding source, license and build instructions
# alongside the independent GPL executable, even in offline APK copies.
cp COPYING "$work/assets/GNU-Go-COPYING.txt"
cp "$work/$archive" "$root/engine/build.sh" "$work/assets/"
# configure removes generated owl tables. Save the target config first,
# generate tables with host tools, then switch back without rerunning configure.
opts=(--without-curses --without-readline --disable-color --disable-socket-support)
export CFLAGS='-O2 -fcommon -std=gnu99 -Wno-implicit-function-declaration -Wno-expansion-to-defined'
CC="$cc" ./configure --quiet --build="$(uname -m)-$host" --host=aarch64-linux-android "${opts[@]}"
mv config.h android-config.h
CFLAGS="$CFLAGS -O0" ./configure --quiet "${opts[@]}"
for dir in utils sgf engine; do make -s -j4 -C "$dir"; done
printf 'tables: $(GGBUILTSOURCES)\n' | make -s -j4 -C patterns -f Makefile -f - tables
mv android-config.h config.h
# Reuse the distribution's file lists, excluding test programs and generators.
sources=()
for item in utils:libutils_a sgf:libsgf_a engine:libengine_a patterns:libpatterns_a interface:gnugo; do
  dir=${item%:*}
  files=$(printf 'list-sources:\n\t@echo $(%s_SOURCES)\n' "${item#*:}" | make -s -C "$dir" -f Makefile -f - list-sources)
  for file in $files; do sources+=("$dir/$file"); done
done
"$cc" $CFLAGS -DHAVE_CONFIG_H -I. -Iutils -Isgf -Iengine -Ipatterns -Iinterface \
  -fPIE -pie -Wl,-z,max-page-size=16384 -Wl,-s "${sources[@]}" -lm -o "$out/libgnugo.so"
