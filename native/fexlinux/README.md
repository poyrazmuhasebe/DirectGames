# x86-64 Linux programs, for Easy Anti-Cheat

Easy Anti-Cheat lets a game in under Wine when the game's maker has switched that on. Valve's "Proton
EasyAntiCheat Runtime" then hands over to a library for x86-64 Linux, and its starter looks into the game's
process (ptrace). Box64 has no complete ptrace, FEX with the changes below has.

FEX runs in its Linux mode with DroidDeck's changes (`droiddeck/`; the ones for anti-cheat are by StonkGuy and maxjivi05).

What it took for Rocket League (2026-12-28, its module of 2026-12-18), as an ordinary app without root:
- Easy Anti-Cheat reads the name, command and state of the game's parent. Windows programs start each other and end;
  Linux then gives the game to process 1, which Android hides from apps, and the answer was launch error 256. Our
  starter `native/extra/parent.c` takes such children itself and stays until the last one has ended.
- Android mounts /proc with `hidepid`, and Easy Anti-Cheat stops at that with launch error 261. DroidDeck's `0029`
  shows the mount without that word: all of the game's own processes are there, other apps' stay hidden, as from
  inside a container on a PC.
- With both: "Easy Anti-Cheat successfully loaded".

`patches/tracer-as-it-is.patch` is ours: a program that asks whether it is being traced gets the kernel's answer.
What stays different from a PC, because it belongs to translating one kind of processor into another: the processor
is described as an x86 one, a program's own list of memory leaves out the translator's, and its own seccomp state is
the one it set up itself.

## Controllers and sound

Wine for Linux finds controllers through SDL: `native/dgpads`, built for x86-64 Linux, lies in the small Linux as
`libSDL2-2.0.so.0` and reads the app's own controller files. Sound goes through The412Banner/directaudio
(LGPL-2.1-or-later): its driver for Wine is built by `fexwine.yml`, and its helper on Android's side,
`app/prebuilt/arm64-v8a/libdirectaudiorelay.so`, is the one of its release `directaudio-linux-v1.2.0`.

## The network list

Android refuses apps two questions that glibc and Wine ask for the list of network cards. Wine's part for it
(`nsiproxy.so`) then broke down in the middle of a request, and every program that had asked waited for ever: Steam at
its start, on phones that keep strictly to the rules (SELinux enforcing). `addresses.c` asks the way Android allows, and
`wine/fixes.py` does the rest, as in the app's other Wines. `fexwine.yml` builds it.

## The package

`pack.sh` (workflow `linuxpack`) puts Wine, the small Linux and FEX into one file, which the app fetches when the first
game of this kind is started (`core/EasyAntiCheat.kt`). `drv/` holds the Windows side of our display and sound parts as
they are in the app's other x86-64 Wine (`wine/winedirect.drv`, The412Banner/directaudio). The driver is Banners-AIO for
Linux; it can do what Halo Infinite's indirect jobs need (Banners-Turnip, `patches/dgc/SOURCE`).
