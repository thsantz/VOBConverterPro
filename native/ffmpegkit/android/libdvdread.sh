#!/usr/bin/env bash
set -euo pipefail

# Build libdvdread as a PIC static library for the active Android NDK target.
if [[ ! -x ./configure ]]; then
  if [[ -x ./autogen.sh ]]; then
    ./autogen.sh
  else
    autoreconf -fi
  fi
fi

./configure \
  --host="${HOST}" \
  --prefix="${LIB_INSTALL_PREFIX}" \
  --disable-shared \
  --enable-static \
  --with-pic

make -j"$(get_cpu_count)"
make install

test -s "${LIB_INSTALL_PREFIX}/lib/pkgconfig/dvdread.pc"
cp "${LIB_INSTALL_PREFIX}"/lib/pkgconfig/*.pc "${INSTALL_PKG_CONFIG_DIR}/"
