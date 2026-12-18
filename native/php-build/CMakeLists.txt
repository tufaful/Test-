cmake_minimum_required(VERSION 3.22.1)
project(openhost_php_runtime LANGUAGES C CXX)

# Verifies prebuilt PHP 8.4 CLI + CGI binaries compiled by build_php_android.sh.
# OpenHost packages them under app/src/main/jniLibs/<ANDROID_ABI>/ with
# packaging.jniLibs.useLegacyPackaging = true so Android extracts them with
# execute permissions into applicationInfo.nativeLibraryDir.

set(PHP_CLI_PATH "${CMAKE_SOURCE_DIR}/../../app/src/main/jniLibs/${ANDROID_ABI}/libphp.so")
set(PHP_CGI_PATH "${CMAKE_SOURCE_DIR}/../../app/src/main/jniLibs/${ANDROID_ABI}/libphp_cgi.so")
set(PHP_MANIFEST_PATH "${CMAKE_SOURCE_DIR}/../../app/src/main/jniLibs/${ANDROID_ABI}/build-manifest.json")

if(EXISTS "${PHP_CLI_PATH}" AND EXISTS "${PHP_CGI_PATH}")
    message(STATUS "OpenHost: Found PHP 8.4 CLI (${PHP_CLI_PATH}) and CGI (${PHP_CGI_PATH}) for ${ANDROID_ABI}")
    if(EXISTS "${PHP_MANIFEST_PATH}")
        message(STATUS "OpenHost: Found runtime build manifest: ${PHP_MANIFEST_PATH}")
    endif()
else()
    message(WARNING "OpenHost: PHP 8.4 native binaries missing for ${ANDROID_ABI}. Run native/php-build/build_php_android.sh with Android NDK r27+.")
endif()
