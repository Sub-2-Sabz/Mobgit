#!/usr/bin/env bash
# Cross-compiles git + libcurl (Mbed TLS) + OpenSSH for Android into jniLibs.
# Needs ANDROID_NDK_HOME. Usage: scripts/build-native.sh [arm64-v8a|armeabi-v7a|x86_64]
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
source "$ROOT/scripts/versions.env"
ABI="${1:-arm64-v8a}"
API=26
case "$ABI" in
  arm64-v8a)   TRIPLE=aarch64-linux-android ;;
  armeabi-v7a) TRIPLE=armv7a-linux-androideabi ;;
  x86_64)      TRIPLE=x86_64-linux-android ;;
  *) echo "Unknown ABI $ABI"; exit 1 ;;
esac
TC="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin"
export CC="$TC/$TRIPLE$API-clang" AR="$TC/llvm-ar" RANLIB="$TC/llvm-ranlib" STRIP="$TC/llvm-strip"
WORK="$ROOT/native-work/$ABI"; PREFIX="$WORK/prefix"; OUT="$ROOT/app/src/main/jniLibs/$ABI"
JOBS="$(nproc)"
LDPAGE="-Wl,-z,max-page-size=16384"
mkdir -p "$WORK" "$PREFIX/lib" "$OUT"
# bionic has pthread and rt inside libc; empty stubs satisfy -lpthread / -lrt.
"$AR" rc "$PREFIX/lib/libpthread.a"; "$AR" rc "$PREFIX/lib/librt.a"

fetch() { # url
  local file="$WORK/${1##*/}"
  [ -f "$file" ] || curl -fL --retry 3 -o "$file" "$1"
  tar -xf "$file" -C "$WORK"
}

# Replaces exact text in a source file and stops the build if the text has changed upstream.
patch_text() { # file old new
  python3 - "$@" <<'PY'
import sys
path, old, new = sys.argv[1:]
source = open(path).read()
if old not in source:
    sys.exit(f"patch_text: expected text not found in {path}: {old!r}")
open(path, "w").write(source.replace(old, new))
PY
}

echo "== Mbed TLS $MBEDTLS"
fetch "https://github.com/Mbed-TLS/mbedtls/releases/download/mbedtls-$MBEDTLS/mbedtls-$MBEDTLS.tar.bz2"
cmake -S "$WORK/mbedtls-$MBEDTLS" -B "$WORK/mbedtls-build" \
  -DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI="$ABI" -DANDROID_PLATFORM="android-$API" -DCMAKE_BUILD_TYPE=MinSizeRel \
  -DCMAKE_INSTALL_PREFIX="$PREFIX" -DCMAKE_INSTALL_LIBDIR=lib -DENABLE_PROGRAMS=OFF -DENABLE_TESTING=OFF
cmake --build "$WORK/mbedtls-build" -j"$JOBS"
cmake --install "$WORK/mbedtls-build"

echo "== curl $CURL"
fetch "https://curl.se/download/curl-$CURL.tar.xz"
(cd "$WORK/curl-$CURL"
 CPPFLAGS="-I$PREFIX/include" LDFLAGS="-L$PREFIX/lib $LDPAGE" ./configure --host="$TRIPLE" --prefix="$PREFIX" \
   --with-mbedtls="$PREFIX" --with-zlib --without-libpsl --without-libidn2 --without-brotli --without-zstd \
   --without-nghttp2 --disable-shared --enable-static --disable-ldap --disable-ftp --disable-file \
   --disable-dict --disable-telnet --disable-tftp --disable-pop3 --disable-imap --disable-smtp \
   --disable-gopher --disable-mqtt --disable-rtsp --disable-smb --disable-manual --disable-docs
 make -j"$JOBS" && make install)

echo "== git $GIT"
# git's Makefile runs its own build steps with SHELL_PATH, which is the Android path,
# so that path has to exist on the build machine too.
if [ ! -x /system/bin/sh ]; then sudo mkdir -p /system/bin; sudo ln -sf /bin/sh /system/bin/sh; fi
fetch "https://www.kernel.org/pub/software/scm/git/git-$GIT.tar.xz"
# Shared storage refuses chmod, which would otherwise stop git from writing .git/config.
patch_text "$WORK/git-$GIT/config.c" \
  'if (chmod(get_lock_file_path(&lock), st.st_mode & 07777) < 0) {' \
  'if (chmod(get_lock_file_path(&lock), st.st_mode & 07777) < 0 && errno != EPERM) {'
# Android 11+ aborts a process over file descriptor slips that are harmless elsewhere.
cat > "$WORK/fdsan.c" <<'C'
#include <dlfcn.h>
__attribute__((constructor)) static void mobgit_relax_fdsan(void)
{
	void (*set_level)(int) = (void (*)(int))dlsym(RTLD_DEFAULT, "android_fdsan_set_error_level");
	if (set_level)
		set_level(0);
}
C
"$CC" -Os -D_GNU_SOURCE -c "$WORK/fdsan.c" -o "$WORK/fdsan.o"
GITFLAGS=(
  CC="$CC" AR="$AR" STRIP="$STRIP" uname_S=Linux uname_M=aarch64 uname_O=Android uname_R=5.0
  prefix=/usr SHELL_PATH=/system/bin/sh
  NO_GETTEXT=1 NO_PERL=1 NO_PYTHON=1 NO_TCLTK=1 NO_EXPAT=1 NO_OPENSSL=1 NO_ICONV=1 NO_RUST=1
  NO_INSTALL_HARDLINKS=1 CSPRNG_METHOD=urandom
  CURL_CONFIG="$PREFIX/bin/curl-config" CURL_CFLAGS="-I$PREFIX/include -DCURL_STATICLIB"
  CURL_LDFLAGS="-lcurl -lmbedtls -lmbedx509 -lmbedcrypto -lz"
  CFLAGS="-Os -I$PREFIX/include -include $ROOT/scripts/android-compat.h" LDFLAGS="-L$PREFIX/lib $LDPAGE $WORK/fdsan.o"
)
(cd "$WORK/git-$GIT"
 make -j"$JOBS" "${GITFLAGS[@]}" git git-remote-http git-sh-setup git-sh-i18n git-submodule
 cp git "$OUT/libgit.so"
 cp git-remote-http "$OUT/libgit_remote_http.so"
 # A separate program in some git versions, built in to git in others.
 if make "${GITFLAGS[@]}" git-sh-i18n--envsubst; then cp git-sh-i18n--envsubst "$OUT/libgit_envsubst.so"; fi
 cp git-submodule "$OUT/libgit_submodule.so"
 cp git-sh-setup "$OUT/libgit_sh_setup.so"
 cp git-sh-i18n "$OUT/libgit_sh_i18n.so")

echo "== OpenSSH $OPENSSH (Ed25519 only, no OpenSSL)"
fetch "https://cdn.openbsd.org/pub/OpenBSD/OpenSSH/portable/openssh-$OPENSSH.tar.gz"
# Android's bzero can't be used through a function pointer; memset can.
patch_text "$WORK/openssh-$OPENSSH/openbsd-compat/explicit_bzero.c" \
  'static void (* volatile ssh_bzero)(void *, size_t) = bzero;' \
  'static void *(* volatile ssh_memset)(void *, int, size_t) = memset;'
patch_text "$WORK/openssh-$OPENSSH/openbsd-compat/explicit_bzero.c" 'ssh_bzero(p, n);' 'ssh_memset(p, 0, n);'
# Android has no crypt(); only the SSH server's password login would use it.
patch_text "$WORK/openssh-$OPENSSH/openbsd-compat/xcrypt.c" \
  'crypted = crypt(password, salt);' \
  'crypted = NULL;'
# Android hides the resolver internals this file needs. It only serves VerifyHostKeyDNS,
# which is off by default, so lookups simply report failure.
cat > "$WORK/openssh-$OPENSSH/openbsd-compat/getrrsetbyname.c" <<'C'
#include "includes.h"
#include "getrrsetbyname.h"

int getrrsetbyname(const char *hostname, unsigned int rdclass, unsigned int rdtype,
    unsigned int flags, struct rrsetinfo **res)
{
	return ERRSET_FAIL;
}

void freerrset(struct rrsetinfo *rrset)
{
}
C
# The defines and configure answers below follow Termux's OpenSSH package for Android.
(cd "$WORK/openssh-$OPENSSH"
 CPPFLAGS="-DHAVE_ATTRIBUTE__SENTINEL__=1 -DBROKEN_SETRESGID" LDFLAGS="$LDPAGE" CFLAGS="-Os" \
 ./configure --host="$TRIPLE" --prefix=/usr --without-openssl --without-zlib --with-cflags=-Dfd_mask=int \
   --disable-strip --disable-libutil --disable-lastlog --disable-utmp --disable-utmpx --disable-wtmp \
   --disable-wtmpx --disable-pututline --disable-pututxline \
   ac_cv_func_bzero=yes ac_cv_search_getrrsetbyname=no ac_cv_member_struct_passwd_pw_gecos=no
 make -k -j"$JOBS" ssh ssh-keygen # -k reports every error in one run
 cp ssh "$OUT/libssh_client.so"
 cp ssh-keygen "$OUT/libssh_keygen.so")

for f in libgit.so libgit_remote_http.so libgit_envsubst.so libssh_client.so libssh_keygen.so; do
  if [ -f "$OUT/$f" ]; then "$STRIP" "$OUT/$f"; fi
done
ls -lh "$OUT"
