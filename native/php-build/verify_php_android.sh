#!/usr/bin/env bash
# Validates built OpenHost PHP 8.4 native binaries:
#   - Presence of libphp.so, libphp_cgi.so, and build-manifest.json
#   - ELF class & machine architecture match for each ABI
#   - Android 15+/16 16 KB (0x4000) LOAD segment alignment
#   - Allowed Android Bionic DT_NEEDED shared libraries only
#   - SHA-256 checksum match against build-manifest.json
# License: GNU GPL-3.0-or-later

set -euo pipefail

ABIS="${1:-arm64-v8a}"
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${SCRIPT_DIR}/../.." && pwd)"
OUT_ROOT="${REPO_ROOT}/app/src/main/jniLibs"

READELF_BIN=""
if [[ -n "${ANDROID_NDK_HOME:-}" ]]; then
  for cand in \
    "${ANDROID_NDK_HOME}/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-readelf" \
    "${ANDROID_NDK_HOME}/toolchains/llvm/prebuilt/darwin-x86_64/bin/llvm-readelf"; do
    if [[ -x "${cand}" ]]; then
      READELF_BIN="${cand}"
      break
    fi
  done
fi
if [[ -z "${READELF_BIN}" ]]; then
  READELF_BIN="$(command -v llvm-readelf || command -v readelf || true)"
fi

if [[ -z "${READELF_BIN}" ]]; then
  echo "WARNING: llvm-readelf/readelf not found — ELF header & alignment checks will be skipped." >&2
fi

expected_machine_regex() {
  case "$1" in
    arm64-v8a) echo "AArch64" ;;
    armeabi-v7a) echo "ARM$" ;;
    x86_64) echo "X86-64" ;;
    *) echo "" ;;
  esac
}

expected_class_regex() {
  case "$1" in
    arm64-v8a|x86_64) echo "ELF64" ;;
    armeabi-v7a) echo "ELF32" ;;
    *) echo "" ;;
  esac
}

is_allowed_needed_lib() {
  case "$1" in
    libc.so|libm.so|libdl.so|liblog.so|libz.so|libandroid.so|libstdc++.so|libc++_shared.so)
      return 0
      ;;
    *)
      return 1
      ;;
  esac
}

FAIL=0
for ABI in ${ABIS}; do
  DIR="${OUT_ROOT}/${ABI}"
  MANIFEST="${DIR}/build-manifest.json"
  echo "==> Verifying ABI: ${ABI} (${DIR})"

  if [[ ! -f "${MANIFEST}" ]]; then
    echo "  [MISSING] ${MANIFEST}"
    FAIL=1
  else
    echo "  [OK] build-manifest.json present"
  fi

  EXP_MACHINE="$(expected_machine_regex "${ABI}")"
  EXP_CLASS="$(expected_class_regex "${ABI}")"

  for BIN in libphp.so libphp_cgi.so; do
    FILE="${DIR}/${BIN}"
    if [[ ! -f "${FILE}" ]]; then
      echo "  [MISSING] ${FILE}"
      FAIL=1
      continue
    fi
    SIZE="$(wc -c < "${FILE}" | tr -d ' ')"
    if [[ "${SIZE}" -lt 102400 ]]; then
      echo "  [FAIL] ${BIN} is unexpectedly small (${SIZE} bytes) — refusing placeholder binary."
      FAIL=1
      continue
    fi
    ACTUAL_SHA="$(sha256sum "${FILE}" | awk '{print $1}')"
    echo "  [OK] ${BIN} (${SIZE} bytes, sha256=${ACTUAL_SHA})"

    # Verify manifest checksum when python3 and manifest are available
    if [[ -f "${MANIFEST}" ]] && command -v python3 >/dev/null 2>&1; then
      KEY="cliSha256"
      if [[ "${BIN}" == "libphp_cgi.so" ]]; then
        KEY="cgiSha256"
      fi
      EXPECTED_SHA="$(python3 -c "import json,sys; d=json.load(open(sys.argv[1])); print(d.get(sys.argv[2],''))" "${MANIFEST}" "${KEY}" 2>/dev/null || true)"
      if [[ -z "${EXPECTED_SHA}" ]]; then
        echo "  [FAIL] Manifest missing ${KEY}"
        FAIL=1
      elif [[ "${ACTUAL_SHA}" != "${EXPECTED_SHA}" ]]; then
        echo "  [FAIL] ${BIN} SHA-256 mismatch vs manifest: expected ${EXPECTED_SHA}, got ${ACTUAL_SHA}"
        FAIL=1
      else
        echo "  [OK] ${BIN} SHA-256 matches build-manifest.json"
      fi
    fi

    if [[ -n "${READELF_BIN}" ]]; then
      HDR="$("${READELF_BIN}" -h "${FILE}")"
      CLASS_LINE="$(echo "${HDR}" | grep "Class:" || true)"
      MACH_LINE="$(echo "${HDR}" | grep "Machine:" || true)"
      TYPE_LINE="$(echo "${HDR}" | grep "Type:" || true)"
      echo "  --- ELF: ${CLASS_LINE} | ${MACH_LINE} | ${TYPE_LINE}"

      if [[ -n "${EXP_CLASS}" ]] && ! echo "${CLASS_LINE}" | grep -qE "${EXP_CLASS}"; then
        echo "  [FAIL] ${BIN} ELF class does not match ${ABI} (expected ${EXP_CLASS})"
        FAIL=1
      fi
      if [[ -n "${EXP_MACHINE}" ]] && ! echo "${MACH_LINE}" | grep -qE "${EXP_MACHINE}"; then
        echo "  [FAIL] ${BIN} ELF machine does not match ${ABI} (expected ${EXP_MACHINE})"
        FAIL=1
      fi

      # Verify DT_NEEDED contains only standard Android Bionic libraries
      NEEDED_LIBS="$("${READELF_BIN}" -d "${FILE}" | sed -n 's/.*Shared library: \[\(.*\)\].*/\1/p' || true)"
      while IFS= read -r lib; do
        [[ -z "${lib}" ]] && continue
        if is_allowed_needed_lib "${lib}"; then
          echo "  [OK] DT_NEEDED: ${lib}"
        else
          echo "  [FAIL] Unexpected non-Bionic DT_NEEDED: ${lib}"
          FAIL=1
        fi
      done <<< "${NEEDED_LIBS}"

      # Verify 16 KB (0x4000) LOAD segment alignment (required for Android 15+/16)
      LOAD_ALIGNS="$("${READELF_BIN}" -lW "${FILE}" | awk '/^[[:space:]]*LOAD/{print $NF}' || true)"
      if [[ -z "${LOAD_ALIGNS}" ]]; then
        echo "  [FAIL] No LOAD segments found in ${BIN}"
        FAIL=1
      else
        while IFS= read -r align_hex; do
          [[ -z "${align_hex}" ]] && continue
          align_dec=$((align_hex))
          if (( align_dec < 16384 )); then
            echo "  [FAIL] ${BIN} LOAD segment alignment ${align_hex} < 0x4000 (16 KB required)"
            FAIL=1
          fi
        done <<< "${LOAD_ALIGNS}"
        echo "  [OK] ${BIN} LOAD alignment >= 0x4000"
      fi
    fi
  done
done

if [[ "${FAIL}" -eq 0 ]]; then
  echo "==> Verification PASSED for ABIs: ${ABIS}"
else
  echo "==> Verification FAILED for ABIs: ${ABIS}" >&2
fi
exit "${FAIL}"
