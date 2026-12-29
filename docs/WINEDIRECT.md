# WineDirect

WineDirect is the part of DirectGames that lets Windows programs show themselves on an Android phone without a Linux desktop system in between. This page explains what that means, how it works, and how it came to be. It describes version 0.8.0. Where the whole app comes from, and what in it is by others, is told in [Where DirectGames comes from](ORIGINS.md).

## In one minute

Windows games run on Android with the help of [Wine](https://www.winehq.org). Wine knows how to be Windows, but it does not know how to be on an Android screen. It expects a *display server*, the program that puts windows on the screen on a Linux computer. Android has none, so apps of this kind usually bring one along: X11 or Wayland. Every picture, every window and every touch then goes through it.

WineDirect leaves the display server out. Wine talks to the app itself, through a small driver written for exactly this, and the app hands the game's finished pictures to Android's display.

    The usual way                          DirectGames

    Windows game                           Windows game
         |                                      |
       Wine                                   Wine + WineDirect
         |                                      |
    X11 or Wayland server                       |
         |                                      |
        app                                    app
         |                                      |
    Android's display                      Android's display

## What is gained

- **One program less** that has to run, use memory and stay in step with the game.
- **The picture is not copied by us.** The game draws straight into the memory the display reads.
- **Less to install.** No X11 or Wayland server, no window manager.
- **The app knows what is going on**: which window is the game, when a picture is ready, when it has really appeared, whether a text box is being used. That is what frame limits, frame generation, the HUD, the phone's keyboard and the automatic fit of gyro aiming work with.

What it does not do: it does not make the graphics chip or the processor faster, and it does not make more games compatible. That is the work of Wine, DXVK, VKD3D-Proton, FEX, Box64 and the graphics drivers.

## The four pieces

| Piece | Where it runs | Written in | Size | Its job |
|---|---|---|---|---|
| [winedirect.drv](../wine/winedirect.drv) | inside Wine | C | about 1,800 lines | tells the app about windows, brings touch and keys back |
| [dgvk](../native/dgvk) | inside the game | Rust | about 3,400 lines | gives the game its screen buffers |
| [dglink](../native/dglink) | between the two sides | Rust | about 300 lines | the messages |
| [dgscreen](../native/dgscreen) | inside the app | Rust | about 3,900 lines | puts everything on the display |

"WineDirect" is the name of the first piece, and often used for all four together.

### How a game's picture gets to the display

1. The game wants to draw, with DirectX for example. DXVK or VKD3D-Proton turns that into Vulkan, the graphics language of the phone's chip.
2. The game asks for a few buffers to draw its pictures into. Here dgvk steps in. It takes the place of the Vulkan library Wine loads, passes everything on to the real graphics driver, and answers only this one part itself: it asks **Android** for the buffers, in the form the display can show directly.
3. dgvk sends each buffer to the app once. From then on both sides hold the same memory.
4. For every finished picture only a small message goes over: "show buffer 3". With it goes a *fence*, a kind of flag that rises when the graphics chip has finished drawing, so nobody has to stand and wait.
5. dgscreen puts that buffer on the display with the next refresh, and sends a fence back that rises when the display no longer needs it. Then the game may draw into it again. A buffer is never reused while it can still be seen.

Upscaling, effects and frame generation are the exception: they make a new picture, so there is a step on the graphics chip in between, but only while they are switched on.

To be exact about "not copied": this is about our part. Android decides at every refresh who puts the layers on the screen: the display chip by itself, or the graphics chip, which then has less time for the game. The app cannot command that, but it can make the first way possible, see below.

### Leaving the graphics chip to the game

Many screens are built in upright, so a game's picture has to be turned on its way out. The display chip of Snapdragon phones can turn a picture by itself, but only if it lies in memory in Qualcomm's compressed form. Since 0.7 the app sees to that:

- dgvk asks for compressed buffers on phones that have them.
- Windows and the mouse pointer are drawn already turned, so they need no turning at all.
- A buffer the display chip reads by itself comes back a refresh later. So the game gets a few more of them, and does not have to wait.
- Android only hears about a change when there is one. A window that stays where it is costs nothing.

Together with other work on speed this brought between 1.4 and 3.3 times as many pictures a second in a test program that draws hardly anything; the numbers are on the [front page](../README.md#speed). Games that keep the graphics chip busy gain less.

### Everything that is not a game picture

Launchers, message boxes and settings windows are drawn by Wine with the processor into ordinary memory, which the app reads. This happens beside the game, in a thread of its own. winedirect.drv reports where each window is, how large it is, which one lies on top, and which part of it has changed.

It does not manage the windows. Wine keeps its own desktop and stacks, moves and activates windows as Windows does, so no window manager is needed. The app draws three layers: the game, ordinary windows over it with holes where the game shows, and the mouse pointer on top, so that moving the pointer never disturbs the game's picture.

### The way back

Touch, mouse, keys and typed text go from the app to winedirect.drv, which hands them to Wine as if they came from a Windows device. It also passes on what the app cannot see for itself: the program's own mouse pointer, whether it holds the pointer in its window, copied text, and whether a text box is in use, so the phone's keyboard can open by itself.

Controllers take another way, straight to the game through shared memory, with the controller part of [Bannerlator](https://github.com/The412Banner/Bannerlator).

### The messages

All of this goes over local sockets, connections that exist only inside the phone. Every message has the same small size, 64 bytes: what kind it is, and up to 15 numbers. A file handle can travel with it, which is how memory and fences are shared. There are 35 kinds; the list is in [dglink](../native/dglink/src/lib.rs).

### OpenGL games

OpenGL is turned into Vulkan by Zink, a part of [Mesa](https://gitlab.freedesktop.org/mesa/mesa). Mesa also expects a display server, so it got a small part of its own ([platform_direct.c](../wine/opengl/platform_direct.c)). After that, OpenGL pictures take the same way as all others.

### Games with Easy Anti-Cheat

These games need a Wine made for Linux on a PC, because Easy Anti-Cheat's own part for Linux is made for that. Since 0.8.0 the app has one, with a small Linux around it, but still without a display server:

- winedirect.drv is built for this Wine, too, and speaks the same messages.
- The game and Wine are PC programs and are translated by FEX. Vulkan is not: FEX hands these calls to a dgvk and a graphics driver made for ARM, so drawing itself is not slowed down by translation.
- There is no Android inside this small Linux, so dgvk cannot ask for display buffers. Here **the app makes them** and sends each one over. From there on everything is as above, and nothing is copied.

How the rest of it works is told in [native/fexlinux](../native/fexlinux/README.md).

### Pictures that do not come from Windows

Mac games and games streamed from Xbox have no Wine, so winedirect.drv and dgvk have nothing to do there. Their pictures go to Android's display directly. When upscaling, effects or frame generation are switched on, they pass through dgscreen as well, so all games have the same choices.

## How it came to be

DirectGames began on 23 December 2026 with a question: [Bannerlator](https://github.com/The412Banner/Bannerlator) had grown to 583 MB, and much of its work goes into X11 and Wayland. Could a small app do without both?

The idea of handing a game's buffers straight to Android's display was not new. Pipetto had shown it for Winlator with [DisplayX](https://github.com/Pipetto-crypto/DisplayX), where the game's pictures skip X11 while windows and input still use it. Three ways were compared:

1. Do the same: only the game's pictures go directly, the X11 server stays for the rest.
2. Write a display driver of our own for Wine, so that nothing else is needed.
3. Do the first now and the second later, inside Bannerlator.

The second was picked, in a new app. It is more work at the start, but has the fewest parts afterwards. The code was written new for it. None of DisplayX's code is used. The dates and changes are in [Where DirectGames comes from](ORIGINS.md).

First came the risky questions: does Wine run in a plain Android process with only a handful of helper libraries, and can the graphics driver be opened there? Both worked. The driver, the messages, the Vulkan part and the screen engine followed, and on the same day at 1:37 PM the first game, DiRT Showdown, ran on an AYN Odin 3 Portal at about 118 pictures a second, with no X11 and no Wayland.

### What was learned on the way

- **Wine has two desktops**, a hidden one and the one that is shown, and gives input to the hidden one until it is told otherwise.
- **Wine's desktop always starts at 60 Hz.** Games take that as their limit, so it is raised to what the screen can do.
- **Some chips read display memory very slowly.** On a Mali-G720 phone, games ran at 5 pictures a second because the app looked into such memory for each picture. Working in ordinary memory brought one of them to between 71 and 96.
- **Drivers do not all mean the same by a buffer.** The free PanVK drivers for Mali draw plain rows, while the phone's display may expect a compressed form. The result is a picture of stripes, so these drivers are given plain buffers.
- **32-bit games** can only use memory at low addresses. Where a driver cannot place its memory there, dgvk does it.

### Since then

- **0.7, 25 December:** the display chip can show games by itself on Snapdragon phones. With that and other work on speed, Vulkan went from 3144 to 4306 pictures a second in the test program, OpenGL from 4297 to 10208.
- **0.7.5, 26 December:** games streamed from Xbox get the same upscaling, effects and frame generation.
- **0.7.8, 28 December:** Mac games do, too.
- **0.8.0, 28 December:** a third Wine, for Easy Anti-Cheat. Rocket League was played online with it.

## Limits

- winedirect.drv is tied to Wine's insides, so each Wine needs its own build. There are three now: for ARM Wine, for x86-64 Wine, and for the x86-64 Linux Wine of games with Easy Anti-Cheat.
- It needs Android 11 or newer, a 64-bit ARM phone, and a graphics driver that can share Android's display buffers.
- It is young. If something on the screen looks wrong, the [logs](../README.md#logs) say what each of the four pieces did.
- With the PanVK drivers for Mali, buffers are plain and not compressed, so there the graphics chip has more to do.

## Licence

winedirect.drv is under the LGPL-2.1 or newer, like Wine. The part for Mesa is under the MIT licence, like Mesa. The rest is under the GPL-3.0, like DirectGames.
