#!/usr/bin/env bash
# pack.sh VERSION : puts together what the app fetches for games with Easy Anti-Cheat (core/EasyAntiCheat.kt).
# Around it: proton/ (DroidDeck-Proton for x86-64 Linux), fexwine/, fexlinux.tzst, x64root.tzst, driver.zip,
# libdgvk.so (arm64 Linux), libdgpads.so (x86-64 Linux), arm64/ (libraries of a new Ubuntu). The result is out/linux-VERSION.tar.zst.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd); version=$1
rm -rf tree out; mkdir -p tree/fex tree/root out

# ---- Wine: without what other parts of the app bring, or no game of this kind has asked for so far.
w=tree/Wine-11.0-19.12-Linux; mv proton/*/files "$w"; mv proton/*/LICENSE* proton/*/PATENTS* "$w/" 2>/dev/null || true
( cd "$w"
  rm -rf share/{fonts,default_pfx,soundfonts,espeak-ng-data,libtashkeel_model.ort,xalia,vkbasalt,steam-overlay-wayland,pyroveil,openxr,media,low_latency_layer,hdr-colorspace,dxvk-nvapi-vkreflex-layer,X11} \
    share/wine/{mono,gecko} lib/{cmake,pkgconfig,x86_64-w64-mingw32,i386-w64-mingw32,vkd3d} lib/wine/{d7vk,dxvk,vkd3d-proton,nvapi,igdext,discord-rpc-bridge,icu} bin/{msidb,xrandr}
  for d in lib/x86_64-linux-gnu lib/i386-linux-gnu; do rm -rf $d/{cmake,pkgconfig,fst,glslang} $d/lib{VkLayer_,dxvk_nvapi,onnxruntime,piper,espeak,lsteamclient_overlay,openxr}*; done
  echo "DroidDeck-Proton 11.0-19.12 for x86-64 Linux" > linux.txt )
# Files of Wine that are there already may not be written to.
cp -f fexwine/x86_64-unix/*.so "$w/lib/wine/x86_64-unix/"
cp -f fexwine/x86_64-windows/*.dll "$w/lib/wine/x86_64-windows/"
# The Windows side of our display and sound parts is the same as in the app's other x86-64 Wine.
for a in x86_64 i386; do cp "$here/drv/$a-windows/"*.drv "$w/lib/wine/$a-windows/"; done

# ---- The small Linux: libraries, and hardly any programs.
zstd -dc x64root.tzst | tar xf - -C tree/root --exclude='dev/*'
( cd tree/root
  mkdir keep && for p in bash dash sh env uname cat ls true; do cp -a usr/bin/$p keep/; done; rm -rf usr/bin usr/sbin/* && mv keep usr/bin
  mkdir keep && mv usr/share/X11 usr/share/zoneinfo usr/share/ca-certificates usr/share/fonts keep/ && rm -rf usr/share && mv keep usr/share
  rm -rf usr/libexec usr/src usr/local usr/include usr/games usr/lib/python3* usr/lib/file usr/lib/apt usr/lib/dpkg usr/lib/systemd usr/lib/udev var/* root run/*
  rm -rf usr/lib/x86_64-linux-gnu/{perl-base,security} usr/lib/x86_64-linux-gnu/lib{z3,apt-pkg,apt-private,db-5.3,sepol,semanage,python3}*
  mkdir -p dev proc sys tmp home var/tmp )
cp libdgpads.so tree/root/usr/lib/x86_64-linux-gnu/ && ln -sf libdgpads.so tree/root/usr/lib/x86_64-linux-gnu/libSDL2-2.0.so.0

# ---- The translator, with the libraries of its own Linux beside it.
zstd -dc fexlinux.tzst | tar xf - -C tree/fex
( cd tree/fex; rm -f bin/{FEXBash,FEXOfflineCompiler,FEXRootFSFetcher,unsquashfs}
  rm -f lib/fex-emu/HostThunks*/lib{GL,cuda,asound}-host.so share/fex-emu/GuestThunks*/lib{GL,cuda,asound}-guest.so )
unzip -q -o driver.zip -d driver; cp "$(find driver -name libvulkan_freedreno.so | head -1)" tree/fex/lib/
cp libdgvk.so tree/fex/lib/libvulkan.so.1
for l in libX11-xcb.so.1 libXau.so.6 libXdmcp.so.6 libbsd.so.0 libmd.so.0 libdrm.so.2 libffi.so.8 libwayland-client.so.0 libxcb.so.1 libxcb-{dri3,present,shm,xfixes}.so.0 libxcb-randr.so.0 libxcb-sync.so.1 libxshmfence.so.1 libz.so.1 libzstd.so.1; do
  [ -e tree/fex/lib/$l ] || cp -L arm64/$l tree/fex/lib/; done
# Programs name their loader by a full path. The slashes are room for the longer names of the app's copies (EasyAntiCheat.place).
at="/data/data/com.directgames////////////////////////////////files/linux/fex/lib"
python3 "$here/fixlibc.py" tree/fex/lib/ld-linux-aarch64.so.1 tree/fex/lib/libc.so.6
for b in tree/fex/bin/*; do
  patchelf --remove-rpath "$b"; patchelf --add-needed libdgroom.so "$b"; patchelf --set-interpreter "$at/ld-linux-aarch64.so.1" "$b"; patchelf --force-rpath --set-rpath "$at" "$b"; done
# Nothing it needs may be missing.
for f in tree/fex/bin/FEX tree/fex/bin/FEXServer tree/fex/lib/libvulkan_freedreno.so tree/fex/lib/libvulkan.so.1 tree/fex/lib/fex-emu/HostThunks/libvulkan-host.so; do
  readelf -d "$f" | grep -oP 'NEEDED.*\[\K[^]]+' | while read -r l; do [ -e "tree/fex/lib/$l" ] || { echo "$f needs $l"; exit 1; }; done; done

# The driver and what stands in front of it find all they ask for, names in libraries too.
for l in libvulkan_freedreno.so libvulkan.so.1; do
  LD_BIND_NOW=1 tree/fex/lib/ld-linux-aarch64.so.1 --library-path tree/fex/lib --preload tree/fex/lib/$l /usr/bin/true 2>&1 | tee said; [ ! -s said ]; done

cat > tree/READ-ME.txt <<T
What DirectGames fetches for games with Easy Anti-Cheat; nothing here is to be installed by hand.
  Wine-11.0-19.12-Linux    Wine (LGPL-2.1-or-later), DroidDeck-Proton 11.0-19.12: github.com/The412Banner/proton-wine
  root                     libraries of Debian trixie, with their own licences (debian.org)
  fex                      FEX (MIT) with DroidDeck's changes (GPL-3.0), glibc (LGPL-2.1-or-later), Mesa's Turnip (MIT)
  libdgvk, libdgpads, libdgroom, winedirect: DirectGames (GPL-3.0-or-later), github.com/The412Banner/DirectGames, native/fexlinux
  winedirectaudio          The412Banner/directaudio (LGPL-2.1-or-later)
T
echo "$version" > tree/version
# The app refuses links that lead out of the package, so they lead inside by the short way, or go.
rm -rf tree/root/etc/alternatives
find tree -type l | while read -r l; do t=$(readlink "$l"); case $t in /*) if [ -e "tree/root$t" ]; then ln -sfnr "tree/root$t" "$l"; else rm "$l"; fi;; esac; done
find tree -xtype l -print -delete
python3 -I - <<'Y'
import os
top = os.path.realpath("tree")
bad = [os.path.join(d, n) for d, ds, fs in os.walk("tree") for n in ds + fs if os.path.islink(os.path.join(d, n)) and (os.readlink(os.path.join(d, n)).startswith("/") or not os.path.normpath(os.path.join(top, os.path.relpath(d, "tree"), os.readlink(os.path.join(d, n)))).startswith(top + "/"))]
if bad: raise SystemExit("leads out: " + " ".join(bad[:9]))
Y
du -sm tree/* | sort -rn
tar -C tree --sort=name --owner=0 --group=0 --numeric-owner -cf - . | zstd -19 -T0 -o "out/linux-$version.tar.zst"
ls -l out; sha256sum out/*
