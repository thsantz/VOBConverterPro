#!/usr/bin/env bash
set -euo pipefail

# libdvdnav requires the libdvdread built immediately before it.
pkg-config --exists 'dvdread >= 6.1.2'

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

test -s "${LIB_INSTALL_PREFIX}/lib/pkgconfig/dvdnav.pc"
cp "${LIB_INSTALL_PREFIX}"/lib/pkgconfig/*.pc "${INSTALL_PKG_CONFIG_DIR}/"
