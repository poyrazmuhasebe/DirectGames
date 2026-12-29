# Where DirectGames comes from

DirectGames is a project of its own. It is not a fork of another app: it began as an empty repository with a design document, and its screen path was written new for it. Like every app of this kind it also stands on the work of many others, and this page says plainly which part is which.

It describes version 0.8.1. All times are US Eastern (EST).

## How it began

[Bannerlator](https://github.com/The412Banner/Bannerlator), an app by the same developer, had grown to 583 MB, and much of its work goes into X11 and Wayland, the display servers Wine expects on Linux. The question was whether a small app could do without both.

The [design document](superpowers/specs/2026-12-23-directgames-design.md) was written before any code. It compares three ways, and picks the one with the fewest parts: a display driver of our own for Wine, which is now called [WineDirect](WINEDIRECT.md).

| When | What | Change |
|---|---|---|
| Dec 23, 12:31 PM | The design document, the first thing in this repository | [ff81627](https://github.com/The412Banner/DirectGames/commit/ff81627e20a012a13ff1285ae9b2953ec215f133) |
| 12:44 PM | Wine runs in a plain Android process with a 14 MB set of helpers | [798f498](https://github.com/The412Banner/DirectGames/commit/798f498a383bddca154489b3a173cee814f90978) |
| 12:46 PM | WineDirect, first version | [801a959](https://github.com/The412Banner/DirectGames/commit/801a959fd1073bc1d895bbfeb0c534a860044d18) |
| 12:49 PM | The messages between Wine and the app, and the Vulkan part | [b72d054](https://github.com/The412Banner/DirectGames/commit/b72d054567cf387760b72631c6b03b491bd36f92) |
| 12:53 PM | The screen engine | [bea6622](https://github.com/The412Banner/DirectGames/commit/bea66224363f344e12cb727ab5c9664489a84296) |
| 1:37 PM | The first game, DiRT Showdown, runs on an AYN Odin 3 Portal | [07c52ca](https://github.com/The412Banner/DirectGames/commit/07c52ca7e31b1244c1ddec5fa010846c4d5b1493) |
| 4:48 PM | OpenGL games | [298ff03](https://github.com/The412Banner/DirectGames/commit/298ff03b25c0a88f770ba0199c25178423c754b1) |
| 9:57 PM | The stores, with Bannerlator's store engine | [6534b53](https://github.com/The412Banner/DirectGames/commit/6534b53143b44546560d7773d458efaaf436188e) |
| Dec 25 | The repository becomes public, with version 0.6 | [Releases](https://github.com/The412Banner/DirectGames/releases) |
| Dec 27 | Mac games, with Machlator | [fc7a7fc](https://github.com/The412Banner/DirectGames/commit/fc7a7fcd3375ca13869a517b3768e13c211ebf56) |
| Dec 28 | Easy Anti-Cheat, with DroidDeck's Wine and FEX | [2d84b87](https://github.com/The412Banner/DirectGames/commit/2d84b8747f4394be6f1e785590d5fa635036d355) |
| Dec 28 | Retro, with the engines of libretro | [55d6727](https://github.com/The412Banner/DirectGames/commit/55d6727e7d38f99226fcee035de1327b508867d5) |

It went this fast because much was known already from Bannerlator, and because AI tools are used in the development.

## What is new here

| Part | What it does | Size |
|---|---|---|
| [winedirect.drv](../wine/winedirect.drv) | Wine's display driver: windows, pointer, touch, keys, clipboard, without a display server | about 1,800 lines of C |
| [dgvk](../native/dgvk) | gives a game screen buffers the display can show directly | about 3,400 lines of Rust |
| [dglink](../native/dglink) | the messages between the two sides | about 300 lines of Rust |
| [dgscreen](../native/dgscreen) | the app's screen engine | about 3,900 lines of Rust |
| [native/retro](../native/retro) | runs libretro's engines and brings their picture into the same screen engine | C++ |
| [The app](../app/src/main/java/com/directgames) | library, menus, settings, starting a game | about 24,000 lines of Kotlin, some of it from Bannerlator and DroidDeck |

Three places in the screen path are not new, and are marked in the code: the description of the screen for HDR ([edid.c](../wine/winedirect.drv/edid.c)) comes from our Wayland work for Bannerlator, the way to tell DirectX versions apart ([api.rs](../native/dgvk/src/api.rs)) is Bannerlator's, and the shaders that convert PC textures for Mali chips are [MaliBridge's](../native/dgvk/shaders/README.md).

## Where the ideas come from

Almost nothing in an app like this is thought of for the first time. This table follows each idea back to the earliest public source we could find. Dates are those of the linked changes. "Earliest found" means just that: if you know an older one, tell us.

| Idea | Earliest found | On the way here | In DirectGames |
|---|---|---|---|
| **Pictures in buffers Android's display can show** | Android itself: [AHardwareBuffer](https://developer.android.com/ndk/reference/group/a-hardware-buffer) (Android 8) and [ASurfaceControl](https://developer.android.com/ndk/reference/group/native-activity) (Android 10). In an X11 server for Android: Termux:X11, [May 25, 2023](https://github.com/termux/termux-x11/commit/ee2224e474ce0c184de7a2c9c454c658f8afe249) | [Bannerlator, June 25, 2026](https://github.com/The412Banner/Bannerlator/commit/c0df0cb4439d097d539dcc213f714d8bd38bd423) | [Dec 23](https://github.com/The412Banner/DirectGames/commit/b72d054567cf387760b72631c6b03b491bd36f92) |
| **A Windows game's pictures past the X11 server** | Pipetto's DisplayX, [June 8, 2026](https://github.com/Pipetto-crypto/DisplayX/commit/7d5844d3e0106949dd1061067d3b1162ca4c1f89) | none, idea only | [Dec 23](https://github.com/The412Banner/DirectGames/commit/801a959fd1073bc1d895bbfeb0c534a860044d18), with no display server at all |
| **A display driver of its own for Wine on Android** | Wine itself: wineandroid.drv by Alexandre Julliard, [May 30, 2017](https://github.com/wine-mirror/wine/commit/e11f2397ac847872fc8e5547c95ad7f0d9ed824b) | none, idea only | WineDirect, [Dec 23](https://github.com/The412Banner/DirectGames/commit/801a959fd1073bc1d895bbfeb0c534a860044d18) |
| **Choosing the processor cores for games** | Winlator 7.0, [June 10, 2024](https://github.com/brunodev85/winlator/releases/tag/v7.0.0) ("Processor Affinity") | [Bannerlator, Aug 6, 2026](https://github.com/The412Banner/Bannerlator/commit/9eefd867db93299f2957d84376fa1d73856a43df) | [Dec 25](https://github.com/The412Banner/DirectGames/commit/534c9fd79fa135fcc5f4f9e5b19fc577fd643311) |
| **Telling a game which cores it has** | Valve's Wine, [Nov 2, 2020](https://github.com/ValveSoftware/wine/commit/edd5fa7c08e2d191b97c231ba18de9eade1cef8f), by Paul Gofman | [Winlator Ludashi, June 22, 2026](https://github.com/StevenMXZ/Winlator-Ludashi/commit/cd656172adf893e77ce2d2c83eff9dcf7667e187), [Bannerlator, Nov 23, 2026](https://github.com/The412Banner/Bannerlator/commit/5013a78b461ce919364a00378e5637452ee5a74e) | [Dec 25](https://github.com/The412Banner/DirectGames/commit/534c9fd79fa135fcc5f4f9e5b19fc577fd643311) |
| **Asking Android for more speed for a game's threads** | Android's [PerformanceHintManager](https://developer.android.com/reference/android/os/PerformanceHintManager) (Android 12) | DroidDeck, [Sep 22, 2026](https://gitlab.com/droiddeck/DroidDeck/-/commit/06e67cd7d529111f9b9cee174c5c7282ebbc9db4) and [Oct 16, 2026](https://gitlab.com/droiddeck/DroidDeck/-/commit/78429c93a846367eee473d41a024f1dfd8c32659); [Bannerlator, Dec 10, 2026](https://github.com/The412Banner/Bannerlator/commit/b9045ad93701d1432c2610ffaa7a8e77148cf672) | [Dec 24](https://github.com/The412Banner/DirectGames/commit/338c42a3dc8c351d92c25f7499083c3b9ee0670e) |
| **The right settings for each game by itself** | Box64's list of programs, [Nov 27, 2022](https://github.com/ptitSeb/box64/commit/06851f8b984574cd1532191feca9765ea07904c0); Valve's [Proton script](https://github.com/ValveSoftware/Proton/blob/HEAD/proton), whose list we use | [GameNative, Dec 5, 2025](https://github.com/utkarshdalal/GameNative/commit/b6ffbfc3e63f22279de48487c4cd233b216febe8) did it on Android; our own shared settings began with [BannerHub, Apr 3, 2026](https://github.com/The412Banner/bannerhub-game-configs/commit/941bbc5a84fdcfff8fc703ca01d2583e5db7c0fe) | [Dec 25](https://github.com/The412Banner/DirectGames/commit/534c9fd79fa135fcc5f4f9e5b19fc577fd643311) |
| **A log for each game** | Valve's Proton, [Jan 18, 2018](https://github.com/ValveSoftware/Proton/commit/4f49e6e29e21e5050299b23a5e7542de10a333ab); on Android Winlator 7.0, [June 10, 2024](https://github.com/brunodev85/winlator/releases/tag/v7.0.0) | [Bannerlator, July 3, 2026](https://github.com/The412Banner/Bannerlator/commit/6cc4d28a14afd5aba57cd5b0df1d603cf7365b90), with names and sign-ins taken out | [Dec 23](https://github.com/The412Banner/DirectGames/commit/1b9cfd0cf313eee1fb8dd3bd50d896c15f6f76ca) |
| **Saying why a game did not start, from its log** | [GameNative, Aug 31, 2026](https://github.com/utkarshdalal/GameNative/commit/c36053ec01634c96ecbc746e056bbe8fe3531f94), by sending the log to a service | none, ours reads the log on the phone, with fixed rules | in the design document, then [Dec 23](https://github.com/The412Banner/DirectGames/commit/afa2a57336635e26dc9ed3bdd1f39442fcdaeed1) |
| **Keeping and preparing shaders** | Valve's Fossilize, [Mar 11, 2018](https://github.com/ValveSoftware/Fossilize/commit/d199419ca18abd0d7099fb182ae66a063b26bb7c); DXVK's state cache, [Sep 21, 2018](https://github.com/doitsujin/dxvk/commit/57dab630b5e6e1517665fca81c07ae6a361c3eec) | [Bannerlator, Dec 11, 2026](https://github.com/The412Banner/Bannerlator/commit/a62ccf1fd40d31325c2fd16f0e60fabd652541a1), with Fossilize | [Dec 23](https://github.com/The412Banner/DirectGames/commit/711344119817eb51d092750787dce82651ed9b70), with DXVK's cache and the driver's own |
| **Frame generation with LSFG** | [Lossless Scaling](https://store.steampowered.com/app/993090/Lossless_Scaling/) by THS; outside Windows lsfg-vk by PancakeTAS, [July 26, 2025](https://github.com/PancakeTAS/lsfg-vk/commit/7c0c29c1e74c51921b2f5455e3dc2472a6bc99c0) | [Bannerlator, Sep 4, 2026](https://github.com/The412Banner/Bannerlator/commit/97e205c3945d050f7d5fe7baab376a7db79e6909) | [Dec 23](https://github.com/The412Banner/DirectGames/commit/2809ebd3ec8a4d01eeaec1b0e49d296b20ed694f) |
| **Controllers through shared memory** | Winlator cmod by coffincolors, [July 14, 2025](https://github.com/coffincolors/winlator/commit/a426c2c6092d596677f136ab15e061195ec5b062) | our own version, Direct controller: [Bannerlator, Oct 15, 2026](https://github.com/The412Banner/Bannerlator/commit/ec04d74995819855ff023aead9efcdcb261538dc) | [Dec 23](https://github.com/The412Banner/DirectGames/commit/54eef9a2502542352f083ab513d7e7dac6471380) |
| **Sound straight to Android's own sound system** | Android's [AAudio](https://developer.android.com/ndk/guides/audio/aaudio/aaudio) (Android 8); the driver is built like the one Wine has for the Mac, [winecoreaudio.drv](https://github.com/wine-mirror/wine/commit/9402089ea91bbde0fb6f700fb79099d7d5b55357) | our own driver, DirectAudio: [Bannerlator, Aug 10, 2026](https://github.com/The412Banner/Bannerlator/commit/d3dfc92c5f678532aa36d6ae6bc8b2a3ef01fc86) | [Dec 23](https://github.com/The412Banner/DirectGames/commit/1b9cfd0cf313eee1fb8dd3bd50d896c15f6f76ca) |
| **The HUD** | MangoHud by FlightlessMango, [Jan 28, 2020](https://github.com/flightlessmango/MangoHud/commit/077cac31f34e8732f14385dcf0d136fb43e8b425), whose look it follows | our own code, [FusionHUD](https://github.com/The412Banner/FusionHUD): [Bannerlator, July 25, 2026](https://github.com/The412Banner/Bannerlator/commit/484532f55dda02608d0273b861c0a801b17b8d22) | [Dec 23](https://github.com/The412Banner/DirectGames/commit/86fb3abe0fa751f5581d7a0ea4fce0626c6fe010) |

## Our own earlier work

Three larger pieces were made by the same developer before DirectGames, and are part of its roots.

### Direct controller

Hands a controller's buttons and sticks to a game through a small piece of shared memory, so that no other program stands in between. DirectGames uses it for every controller.

| When | What |
|---|---|
| Oct 15, 2026 | [The shared memory, in Rust](https://github.com/The412Banner/Bannerlator/commit/ec04d74995819855ff023aead9efcdcb261538dc) |
| Oct 16 | [XInput files for Windows that read it directly](https://github.com/The412Banner/Bannerlator/commit/989070324c1d54a747117c69022f0a55bcbc7720) |
| Dec 6 | [The same for DirectInput](https://github.com/The412Banner/Bannerlator/commit/a7370bbc5702911c8d5e293c19da8c956d872c9f) |
| Dec 23 | [In DirectGames](https://github.com/The412Banner/DirectGames/commit/54eef9a2502542352f083ab513d7e7dac6471380) |

Before it, Winlator cmod already shared a controller's state this way, [July 14, 2025](https://github.com/coffincolors/winlator/commit/a426c2c6092d596677f136ab15e061195ec5b062). Our code and its format are our own.

### DirectAudio

A sound driver for Wine that plays straight through Android's AAudio, without PulseAudio or an ALSA server. It has a [repository of its own](https://github.com/The412Banner/directaudio) (LGPL-2.1 or later), and other apps may use it under that licence. It is the sound of the Windows games in DirectGames.

| When | What |
|---|---|
| Aug 10, 2026 | [A choice in Bannerlator](https://github.com/The412Banner/Bannerlator/commit/d3dfc92c5f678532aa36d6ae6bc8b2a3ef01fc86) |
| Aug 11 | [Published as DirectAudio v1](https://github.com/The412Banner/directaudio/commit/cd6b4a3c9bdf98ca25f90cbc4e25e55e10cfb740) |
| Dec 23 | [In DirectGames, from the first version](https://github.com/The412Banner/DirectGames/commit/1b9cfd0cf313eee1fb8dd3bd50d896c15f6f76ca) |
| Dec 28 | [In its Wine for Easy Anti-Cheat](https://github.com/The412Banner/DirectGames/commit/3ba311c66c85815a3061da6c2b82ce3d52816ffc) |

Its structure follows Wine's own sound driver for the Mac. Some later fixes are by MaxsTechReview and Kurt Himebauch, see its [AUTHORS](https://github.com/The412Banner/directaudio/blob/HEAD/AUTHORS).

### Wayland on Android

A Wayland server inside Bannerlator, for Wine's own Wayland driver. DirectGames was made to do without such a server, so it does not contain one. What was learned there about display buffers, timing and HDR went into it all the same.

| When | What |
|---|---|
| July 18, 2026 | [The work begins](https://github.com/The412Banner/Bannerlator/commit/a3f7334f3bc453c6c9a6927366066f33fac7933a) |
| Sep 13 | [A game's pictures reach the display without a copy](https://github.com/The412Banner/Bannerlator/commit/2ba85ebcd1945fd5a7912fbffc49d1095ca33dbb) |
| Sep 14 | [HDR10](https://github.com/The412Banner/Bannerlator/commit/25dd603423a4c59204cfcb475dfbe2b8d0a7c6e7) |
| Sep 17 | [The screen's description for HDR in our Wine](https://github.com/The412Banner/proton-wine/commit/f8d48977dce4e0000aa3a3affa1c775eaad9935f), which WineDirect uses today |
| Dec 20 | [Written new in Rust](https://github.com/The412Banner/Bannerlator/commit/1b1f9f3d80481a6a77e64b7de5452db67de17279); its effects and frame generation are in DirectGames, too |

It rests on Wine's Wayland driver by Alexandros Frantzis, [Aug 31, 2021](https://github.com/wine-mirror/wine/commit/2a79056e9a790d2a0b999bccc61cf886be8e8c00). The first Wayland server on Android we found is Termux:X11, [Aug 10, 2019](https://github.com/termux/termux-x11/commit/48fd564d21b3f77aecd2308bc972f5e77e643ce8), which later became the X11 server it is known as.

## What comes from Bannerlator

Besides the three above: frame generation, screen effects, the HUD, the on-screen buttons' pictures, the desktop's look and the base of the store engine. Bannerlator has roots of its own: it continues Star Bionic (today [winhub](https://github.com/winhub-emu/winhub)), which goes back by way of [Winlator cmod](https://github.com/coffincolors/winlator) to [Winlator](https://github.com/brunodev85/winlator). What was copied is listed in [native/bannerlator](../native/bannerlator/README.md).

## What comes from others

- **Running Windows games:** Wine, Proton, DXVK, VKD3D-Proton, FEX, Box64 and Mesa. Game compatibility is largely their work.
- **Stores:** Steam from WinNative by way of Bannerlator, Epic from Legendary and GameNative, GOG from heroic-gogdl and comet, Amazon from nile and GameNative, Xbox from Xodus and Nexus, EA, Ubisoft and Rockstar from DroidDeck.
- **Recomps and Easy Anti-Cheat:** DroidDeck. **Mac games:** Machlator by K1rAQu. **Retro:** libretro and the makers of its engines.
- **Ideas:** giving a game's pictures straight to Android's display was first shown for Winlator by Pipetto's [DisplayX](https://github.com/Pipetto-crypto/DisplayX). DirectGames did not invent that. It takes it further, to windows, touch and keys, and uses none of DisplayX's code.

The full list with licences is in [CREDITS.md](CREDITS.md).

### Their first public changes

| Project | Began | Project | Began |
|---|---|---|---|
| VKD3D-Proton (as vkd3d) | [Sep 21, 2016](https://github.com/HansKristian-Work/vkd3d-proton/commit/9f3ffd7287b25e1c96e7e45c62660a0af321232a) | Legendary (Epic) | [Mar 25, 2020](https://github.com/legendary-gl/legendary/commit/7a469af959d6173259d258ddce336c64c63e655b) |
| DXVK | [Oct 10, 2017](https://github.com/doitsujin/dxvk/commit/00e63d71a97e0fb3a71dc4e94902a4379dc05da9) | heroic-gogdl (GOG) | [Jan 18, 2022](https://github.com/Heroic-Games-Launcher/heroic-gogdl/commit/555de6eccde858ae328c7c4cbffe633f72b29918) |
| Proton's script | [Jan 18, 2018](https://github.com/ValveSoftware/Proton/commit/4f49e6e29e21e5050299b23a5e7542de10a333ab) | nile (Amazon) | [Mar 4, 2022](https://github.com/imLinguin/nile/commit/72718ccc63db5c13fa5d75929813246303893ac1) |
| FEX | [Nov 16, 2018](https://github.com/FEX-Emu/FEX/commit/dce985f8593af3eed94c89c12a9daac59d78b8e3) | comet (GOG online) | [May 9, 2022](https://github.com/imLinguin/comet/commit/ee771ae67c7aaf7cd0d158daed8ee44a0a224032) |
| Box64 | [Dec 1, 2020](https://github.com/ptitSeb/box64/commit/80a8bf0ce1d73d1f8b3f8d1aebd60106a1c39351) | Maxima (EA) | [Aug 20, 2023](https://github.com/ArmchairDevelopers/Maxima/commit/c1948d9aaab1aa71183c5ffcd2de43772ca8cb1a) |
| Winlator | [July 26, 2023](https://github.com/brunodev85/winlator/commit/2bc3a20fae2e1fd242de005582def51e12b521f0) | Xodus (Xbox) | [Nov 10, 2025](https://github.com/xodus-gaming/xodus/commit/628bfe2cb82d09167f67b89c244d57531d757272) |
| GameNative (as Pluvia) | [Oct 5, 2024](https://github.com/utkarshdalal/GameNative/commit/9981ece3285cdfb5f692fc299b30e25274bf3afc) | WinNative's Steam client | [May 19, 2026](https://github.com/The412Banner/WinNative/commit/06427231be194eb138a5db5ea441ad21a98c423d) (in a copy) |
| Bannerlator | [June 18, 2026](https://github.com/The412Banner/Bannerlator/commit/60dce2465347a4ceb218260449e6f580c4947dbb) | CyPort-Android, from which Machlator came | [Nov 27, 2026](https://github.com/K1rAQu/CyPort-Android/commit/6abeeddb73dead6e033f1a125afff6bbbcc9660d) |

WinNative's own repository is no longer public. Its code lives on in copies, and its credit stays.

## Other apps with the same goal

Several apps now show games on Android without copying the picture, and most use the same open projects for the rest. Similar features and similar names follow from that. They do not make one app a copy of another; the code does.

## See for yourself

- The [history](https://github.com/The412Banner/DirectGames/commits/main) shows every change since the design document, with its date.
- The [progress log](../PROGRESS_LOG.md) says what was tried, what worked and what did not.
- The [code](https://github.com/The412Banner/DirectGames) is open under the GPL-3.0. Anyone may compare it with any other project.

If you find something of yours here that is not credited, please [open an issue](https://github.com/The412Banner/DirectGames/issues) and name the file. It will be looked at and put right.
