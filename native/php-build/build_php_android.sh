#!/usr/bin/env bash
# Reproducible PHP 8.4 Android NDK cross-compilation script for OpenHost
# License: GNU GPL-3.0-or-later
#
# Prioritizes arm64-v8a by default. Only add additional ABIs after building
# and verifying them on real devices or matching emulators:
#   ABIS="arm64-v8a" ./native/php-build/build_php_android.sh
#
# Outputs per ABI under app/src/main/jniLibs/<ABI>/:
#   - libphp.so            (PHP 8.4 CLI binary, packaged via useLegacyPackaging = true)
#   - libphp_cgi.so        (PHP 8.4 CGI binary for HTTP request execution)
#   - build-manifest.json  (version, ABI, API, NDK, SHA-256 checksums, extensions)
#
# Pinned checksums (verified against official upstream releases 2026-12-18):
#   - PHP 8.4.29 (security release, 2026-12-17): https://www.php.net/releases/index.php?json&version=8.4
#   - SQLite 3.55.0 (2026): https://www.sqlite.org/download.html (official SHA3-256 + locally computed SHA-256)
#
# Release builds MUST set RELEASE_BUILD=1 (checksum verification is mandatory and cannot be bypassed).
#   RELEASE_BUILD=1 ABIS="arm64-v8a" ./native/php-build/build_php_android.sh

set -euo pipefail

PHP_VERSION="${PHP_VERSION:-8.4.29}"
PHP_SHA256="${PHP_SHA256:-f9b561a9990affaf48d0bec376a6b8c15c3324db0eac178b2a90a31bd285db47}"
SQLITE_YEAR="${SQLITE_YEAR:-2026}"
SQLITE_VERSION="${SQLITE_VERSION:-3.55.0}"
SQLITE_VERSION_NUM="${SQLITE_VERSION_NUM:-3550000}"
SQLITE_SHA3_256="${SQLITE_SHA3_256:-d1ae05ff834bde94ce8d795034d3727ea12fae09711b96703539ba580b824214}"
SQLITE_SHA256="${SQLITE_SHA256:-c3408626159420e3096ff78825648787eb92e3e1250ecbae1ea096cfeb1fd782}"

RELEASE_BUILD="${RELEASE_BUILD:-0}"
ALLOW_UNVERIFIED_SOURCE="${ALLOW_UNVERIFIED_SOURCE:-0}"

API_LEVEL="${API_LEVEL:-26}"
ABIS="${ABIS:-arm64-v8a}"

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${SCRIPT_DIR}/../.." && pwd)"
WORK_DIR="${SCRIPT_DIR}/.work"
OUT_ROOT="${REPO_ROOT}/app/src/main/jniLibs"

require_tool() {
  if ! command -v "$1" >/dev/null 2>&1; then
    echo "ERROR: Required build tool '$1' is not installed on this host." >&2
    exit 1
  fi
}

echo "==> Checking host build prerequisites..."
for tool in curl tar xz make bison re2c autoconf automake libtoolize pkg-config sha256sum unzip; do
  require_tool "$tool"
done

if [[ "${RELEASE_BUILD}" == "1" && "${ALLOW_UNVERIFIED_SOURCE}" == "1" ]]; then
  echo "ERROR: ALLOW_UNVERIFIED_SOURCE=1 is forbidden when RELEASE_BUILD=1." >&2
  exit 1
fi

if [[ -z "${ANDROID_NDK_HOME:-}" ]]; then
  echo "ERROR: ANDROID_NDK_HOME is not set. Install Android NDK r27+ and export ANDROID_NDK_HOME." >&2
  exit 1
fi

HOST_OS="$(uname -s)"
HOST_ARCH="$(uname -m)"
case "${HOST_OS}:${HOST_ARCH}" in
  Linux:x86_64) HOST_TAG="linux-x86_64" ;;
  Darwin:x86_64) HOST_TAG="darwin-x86_64" ;;
  Darwin:arm64) HOST_TAG="darwin-x86_64" ;; # NDK ships universal/x86_64 tag
  *)
    echo "ERROR: Unsupported build host ${HOST_OS}:${HOST_ARCH}" >&2
    exit 1
    ;;
esac

TOOLCHAIN="${ANDROID_NDK_HOME}/toolchains/llvm/prebuilt/${HOST_TAG}"
if [[ ! -d "${TOOLCHAIN}/bin" ]]; then
  echo "ERROR: NDK LLVM toolchain not found at ${TOOLCHAIN}/bin" >&2
  exit 1
fi

NDK_VERSION="unknown"
if [[ -f "${ANDROID_NDK_HOME}/source.properties" ]]; then
  NDK_VERSION="$(grep '^Pkg.Revision' "${ANDROID_NDK_HOME}/source.properties" | cut -d= -f2 | tr -d '[:space:]')"
fi
echo "==> Using Android NDK ${NDK_VERSION} (${HOST_TAG}), target API ${API_LEVEL}, ABIs: ${ABIS}"

mkdir -p "${WORK_DIR}" "${OUT_ROOT}"

verify_sha256() {
  local file="$1"
  local expected="$2"
  local actual
  actual="$(sha256sum "$file" | awk '{print $1}')"
  if [[ -z "$expected" ]]; then
    if [[ "${RELEASE_BUILD}" == "1" || "${ALLOW_UNVERIFIED_SOURCE}" != "1" ]]; then
      echo "ERROR: Missing expected SHA-256 checksum for ${file}. Pin a verified checksum (or set ALLOW_UNVERIFIED_SOURCE=1 only for local experiments)." >&2
      exit 1
    fi
    echo "WARNING: Proceeding with unverified SHA-256 for ${file}: ${actual}" >&2
  elif [[ "$actual" != "$expected" ]]; then
    echo "ERROR: SHA-256 mismatch for ${file}: expected ${expected}, got ${actual}" >&2
    exit 1
  fi
  echo "$actual"
}

verify_sha3_256() {
  local file="$1"
  local expected="$2"
  local actual=""
  if [[ -z "$expected" ]]; then
    if [[ "${RELEASE_BUILD}" == "1" ]]; then
      echo "ERROR: Missing expected SHA3-256 checksum for ${file} in release build." >&2
      exit 1
    fi
    return 0
  fi
  if command -v python3 >/dev/null 2>&1; then
    actual="$(python3 -c 'import hashlib,sys; print(hashlib.sha3_256(open(sys.argv[1],"rb").read()).hexdigest())' "$file")"
  elif command -v openssl >/dev/null 2>&1 && openssl dgst -sha3-256 "$file" >/dev/null 2>&1; then
    actual="$(openssl dgst -sha3-256 "$file" | awk '{print $NF}')"
  else
    if [[ "${RELEASE_BUILD}" == "1" ]]; then
      echo "ERROR: python3 or openssl with sha3-256 support is required to verify ${file} in release builds." >&2
      exit 1
    fi
    echo "WARNING: Neither python3 nor sha3-256-capable openssl found; skipping SHA3-256 check (SHA-256 still enforced)." >&2
    return 0
  fi
  if [[ "$actual" != "$expected" ]]; then
    echo "ERROR: SHA3-256 mismatch for ${file}: expected ${expected}, got ${actual}" >&2
    exit 1
  fi
  echo "$actual"
}

# 1. Fetch & verify PHP 8.4 source archive BEFORE extraction
PHP_TAR="php-${PHP_VERSION}.tar.xz"
PHP_SRC="${WORK_DIR}/php-${PHP_VERSION}"
if [[ ! -f "${WORK_DIR}/${PHP_TAR}" ]]; then
  echo "==> Downloading PHP ${PHP_VERSION} source..."
  curl -fsSL "https://www.php.net/distributions/${PHP_TAR}" -o "${WORK_DIR}/${PHP_TAR}"
fi
echo "==> Verifying SHA-256 for ${PHP_TAR}..."
PHP_TAR_HASH="$(verify_sha256 "${WORK_DIR}/${PHP_TAR}" "${PHP_SHA256}")"
if [[ ! -d "${PHP_SRC}" ]]; then
  tar -xf "${WORK_DIR}/${PHP_TAR}" -C "${WORK_DIR}"
fi

# Android Bionic (API 21+ / LP64) removes getdtablesize() from <unistd.h>, causing
# ext/standard/php_fopen_wrapper.c to fail under Clang C99+ (-Wimplicit-function-declaration).
# Map getdtablesize() to POSIX sysconf(_SC_OPEN_MAX) with RLIMIT_NOFILE fallback via main/php.h.
PHP_H="${PHP_SRC}/main/php.h"
if [[ ! -f "${PHP_H}" ]]; then
  echo "ERROR: Expected ${PHP_H} in extracted PHP source." >&2
  exit 1
fi
if ! grep -q 'openhost_android_getdtablesize' "${PHP_H}"; then
  echo "==> Patching ${PHP_H} for Android Bionic getdtablesize() compatibility..."
  awk '
    !done && /^#[ \t]*include[ \t]+"zend\.h"/ {
      print
      print ""
      print "/* Android Bionic omits getdtablesize() from <unistd.h>; map to sysconf(_SC_OPEN_MAX). */"
      print "#if defined(__ANDROID__) && !defined(getdtablesize)"
      print "# include <unistd.h>"
      print "# include <sys/resource.h>"
      print "static inline int openhost_android_getdtablesize(void) {"
      print "    long max_fd = sysconf(_SC_OPEN_MAX);"
      print "    if (max_fd > 0) {"
      print "        return (int)max_fd;"
      print "    }"
      print "    struct rlimit rl;"
      print "    if (getrlimit(RLIMIT_NOFILE, &rl) == 0 && rl.rlim_cur != RLIM_INFINITY && rl.rlim_cur > 0) {"
      print "        return (int)rl.rlim_cur;"
      print "    }"
      print "    return 1024;"
      print "}"
      print "# define getdtablesize() openhost_android_getdtablesize()"
      print "#endif"
      done = 1
      next
    }
    { print }
    END {
      if (!done) {
        exit 2
      }
    }
  ' "${PHP_H}" > "${PHP_H}.tmp"
  mv "${PHP_H}.tmp" "${PHP_H}"
fi

# 2. Fetch & verify SQLite amalgamation BEFORE extraction (Android NDK sysroot does not ship sqlite3.h/libsqlite3)
SQLITE_DIR_NAME="sqlite-amalgamation-${SQLITE_VERSION_NUM}"
SQLITE_ZIP="${SQLITE_DIR_NAME}.zip"
SQLITE_SRC="${WORK_DIR}/${SQLITE_DIR_NAME}"
if [[ ! -f "${WORK_DIR}/${SQLITE_ZIP}" ]]; then
  echo "==> Downloading SQLite amalgamation ${SQLITE_VERSION} (${SQLITE_VERSION_NUM})..."
  curl -fsSL "https://www.sqlite.org/${SQLITE_YEAR}/${SQLITE_ZIP}" -o "${WORK_DIR}/${SQLITE_ZIP}"
fi
echo "==> Verifying SHA-256 & SHA3-256 for ${SQLITE_ZIP}..."
SQLITE_ZIP_HASH="$(verify_sha256 "${WORK_DIR}/${SQLITE_ZIP}" "${SQLITE_SHA256}")"
SQLITE_ZIP_SHA3_HASH="$(verify_sha3_256 "${WORK_DIR}/${SQLITE_ZIP}" "${SQLITE_SHA3_256}")"
if [[ ! -d "${SQLITE_SRC}" ]]; then
  unzip -q "${WORK_DIR}/${SQLITE_ZIP}" -d "${WORK_DIR}"
fi

JOBS="$(command -v nproc >/dev/null 2>&1 && nproc || echo 4)"

for ABI in ${ABIS}; do
  case "${ABI}" in
    arm64-v8a)
      TARGET="aarch64-linux-android"
      ;;
    armeabi-v7a)
      TARGET="armv7a-linux-androideabi"
      ;;
    x86_64)
      TARGET="x86_64-linux-android"
      ;;
    *)
      echo "ERROR: Unsupported ABI '${ABI}'. Supported: arm64-v8a armeabi-v7a x86_64" >&2
      exit 1
      ;;
  esac

  echo "============================================================"
  echo "==> Building PHP ${PHP_VERSION} for ${ABI} (API ${API_LEVEL})"
  echo "============================================================"

  PREFIX="${WORK_DIR}/sysroot-${ABI}"
  BUILD_DIR="${WORK_DIR}/build-${ABI}"
  rm -rf "${PREFIX}" "${BUILD_DIR}"
  mkdir -p "${PREFIX}/include" "${PREFIX}/lib/pkgconfig" "${BUILD_DIR}"

  export CC="${TOOLCHAIN}/bin/${TARGET}${API_LEVEL}-clang"
  export CXX="${TOOLCHAIN}/bin/${TARGET}${API_LEVEL}-clang++"
  export AR="${TOOLCHAIN}/bin/llvm-ar"
  export LD="${TOOLCHAIN}/bin/ld.lld"
  export RANLIB="${TOOLCHAIN}/bin/llvm-ranlib"
  export STRIP="${TOOLCHAIN}/bin/llvm-strip"
  export READELF="${TOOLCHAIN}/bin/llvm-readelf"

  if [[ ! -x "${CC}" ]]; then
    echo "ERROR: Compiler not found: ${CC}" >&2
    exit 1
  fi

  # Step A: Compile static libsqlite3.a into per-ABI prefix (Public Domain)
  echo "--> Compiling static SQLite3 (${SQLITE_VERSION_NUM}) for ${ABI}..."
  "${CC}" -O2 -fPIC -DANDROID \
    -DSQLITE_THREADSAFE=1 \
    -DSQLITE_ENABLE_FTS5 \
    -DSQLITE_ENABLE_JSON1 \
    -DSQLITE_ENABLE_RTREE \
    -DSQLITE_ENABLE_COLUMN_METADATA \
    -c "${SQLITE_SRC}/sqlite3.c" -o "${PREFIX}/sqlite3.o"
  "${AR}" rcs "${PREFIX}/lib/libsqlite3.a" "${PREFIX}/sqlite3.o"
  cp "${SQLITE_SRC}/sqlite3.h" "${SQLITE_SRC}/sqlite3ext.h" "${PREFIX}/include/"

  cat > "${PREFIX}/lib/pkgconfig/sqlite3.pc" <<EOF
prefix=${PREFIX}
exec_prefix=\${prefix}
libdir=\${exec_prefix}/lib
includedir=\${prefix}/include

Name: SQLite
Description: SQL database engine (amalgamation)
Version: ${SQLITE_VERSION}
Libs: -L\${libdir} -lsqlite3 -lm -ldl
Cflags: -I\${includedir}
EOF

  # Step B: Cross-compile PHP 8.4 CLI + CGI binaries with 16 KB ELF alignment
  export PKG_CONFIG_PATH="${PREFIX}/lib/pkgconfig"
  export PKG_CONFIG_LIBDIR="${PREFIX}/lib/pkgconfig"
  export CFLAGS="-O2 -fPIE -fPIC -DANDROID -I${PREFIX}/include"
  export CXXFLAGS="${CFLAGS}"
  # -Wl,-z,max-page-size=16384 is required for Android 15+/16 16 KB page-size devices
  export LDFLAGS="-pie -Wl,-z,max-page-size=16384 -L${PREFIX}/lib"
  export SQLITE_CFLAGS="-I${PREFIX}/include"
  export SQLITE_LIBS="-L${PREFIX}/lib -lsqlite3 -lm -ldl"
  # Keep ZLIB_CFLAGS non-empty so pkg.m4 skips pkg-config lookup (NDK sysroot has no zlib.pc)
  export ZLIB_CFLAGS=" "
  export ZLIB_LIBS="-lz"

  pushd "${BUILD_DIR}" >/dev/null
  "${PHP_SRC}/configure" \
    --host="${TARGET}" \
    --prefix="${PREFIX}/php" \
    --disable-all \
    --enable-cli \
    --enable-cgi \
    --enable-ctype \
    --enable-filter \
    --enable-session \
    --enable-tokenizer \
    --enable-mbstring \
    --disable-mbregex \
    --with-sqlite3 \
    --enable-pdo \
    --with-pdo-sqlite \
    --with-zlib \
    --disable-opcache \
    --disable-phpdbg \
    --disable-rpath \
    --without-pear \
    --without-iconv \
    ac_cv_func_getaddrinfo=yes \
    ac_cv_func_fdatasync=yes \
    ac_cv_func_malloc_0_nonnull=yes \
    ac_cv_func_realloc_0_nonnull=yes \
    php_cv_cc_dashr=no

  # Android NDK Bionic (API 26) exports hidden/incomplete resolver symbols such as
  # __res_nsearch, __dn_skipname, res_search, and dn_expand in libc, causing PHP 8.4's
  # PHP_CHECK_FUNC checks (which do not honor ac_cv_func_*=no) to enable resolver paths
  # whose headers (struct __res_state, res_ninit, res_nsearch, res_nclose, dn_skipname)
  # are missing in <resolv.h>. Disable those macros deterministically in php_config.h
  # while keeping getaddrinfo/gethostbyname/gethostbyaddr enabled.
  PHP_CONFIG_H="main/php_config.h"
  if [[ ! -f "${PHP_CONFIG_H}" ]]; then
    echo "ERROR: Expected ${PHP_CONFIG_H} after configure." >&2
    exit 1
  fi
  DNS_DISABLE_MACROS=(
    HAVE_RES_NSEARCH
    HAVE___RES_NSEARCH
    HAVE_RES_NINIT
    HAVE___RES_NINIT
    HAVE_RES_NDESTROY
    HAVE___RES_NDESTROY
    HAVE_RES_NCLOSE
    HAVE___RES_NCLOSE
    HAVE_RES_SEARCH
    HAVE___RES_SEARCH
    HAVE_DN_EXPAND
    HAVE___DN_EXPAND
    HAVE_DN_SKIPNAME
    HAVE___DN_SKIPNAME
    HAVE_DNS_SEARCH
    HAVE___DNS_SEARCH
    HAVE_DNS_SEARCH_FUNC
    HAVE_FULL_DNS_FUNCS
  )
  for macro in "${DNS_DISABLE_MACROS[@]}"; do
    sed -i -E "s|^#define[[:space:]]+${macro}([[:space:]].*)?$|/* #undef ${macro} */|" "${PHP_CONFIG_H}"
  done
  echo "==> DNS macros in ${PHP_CONFIG_H} after Android Bionic override:"
  grep -E 'HAVE_.*(DNS|RES_|DN_)' "${PHP_CONFIG_H}" || true
  for macro in "${DNS_DISABLE_MACROS[@]}"; do
    if grep -qE "^#define[[:space:]]+${macro}([[:space:]]|$)" "${PHP_CONFIG_H}"; then
      echo "ERROR: Failed to undefine ${macro} in ${PHP_CONFIG_H}." >&2
      exit 1
    fi
  done

  make -j"${JOBS}"

  if [[ ! -f "sapi/cli/php" || ! -f "sapi/cgi/php-cgi" ]]; then
    echo "ERROR: Expected sapi/cli/php and sapi/cgi/php-cgi outputs were not produced." >&2
    exit 1
  fi

  "${STRIP}" "sapi/cli/php" "sapi/cgi/php-cgi"

  DEST="${OUT_ROOT}/${ABI}"
  mkdir -p "${DEST}"
  cp "sapi/cli/php" "${DEST}/libphp.so"
  cp "sapi/cgi/php-cgi" "${DEST}/libphp_cgi.so"
  chmod 755 "${DEST}/libphp.so" "${DEST}/libphp_cgi.so"

  CLI_HASH="$(sha256sum "${DEST}/libphp.so" | awk '{print $1}')"
  CGI_HASH="$(sha256sum "${DEST}/libphp_cgi.so" | awk '{print $1}')"
  BUILT_AT="$(date -u +"%Y-%m-%dT%H:%M:%SZ")"

  cat > "${DEST}/build-manifest.json" <<EOF
{
  "phpVersion": "${PHP_VERSION}",
  "phpSourceSha256": "${PHP_TAR_HASH}",
  "sqliteVersion": "${SQLITE_VERSION}",
  "sqliteAmalgamation": "${SQLITE_VERSION_NUM}",
  "sqliteSourceSha256": "${SQLITE_ZIP_HASH}",
  "sqliteSourceSha3_256": "${SQLITE_ZIP_SHA3_HASH}",
  "abi": "${ABI}",
  "apiLevel": ${API_LEVEL},
  "ndkVersion": "${NDK_VERSION}",
  "pageSizeAlignment": 16384,
  "builtAtUtc": "${BUILT_AT}",
  "cliBinary": "libphp.so",
  "cliSha256": "${CLI_HASH}",
  "cgiBinary": "libphp_cgi.so",
  "cgiSha256": "${CGI_HASH}",
  "configuredExtensions": [
    "sqlite3", "pdo", "pdo_sqlite", "json", "mbstring", "ctype", "filter", "session", "tokenizer", "zlib"
  ]
}
EOF

  echo "==> Installed ${DEST}/libphp.so (${CLI_HASH})"
  echo "==> Installed ${DEST}/libphp_cgi.so (${CGI_HASH})"
  echo "==> Wrote ${DEST}/build-manifest.json"
  popd >/dev/null
done

echo "==> Running post-build verification..."
"${SCRIPT_DIR}/verify_php_android.sh" "${ABIS}"
