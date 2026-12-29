# JJKPP Mobile

Phantom Parade with its own private server, running entirely on an Android phone.

**[Download the latest version](https://github.com/144NdoR/PRIV-Mobile/releases/latest)**: take the `.apk`, not the "Source code" files. The release notes explain how to install it and what to expect.

> This is an early version. Things could be broken, missing, or different from what you see on the PC client.

An unofficial fan project, not connected to or endorsed by the makers or publishers of the game. The game itself isn't in the app: it is loaded from the game's own download servers at the first start. The app does contain the game's data tables, which the private server needs, and the files of the few JP characters that the Global version doesn't have.

## What is in this repository

JJKPP Mobile is a changed version of [WinHub 2.0](https://github.com/winhub-emu/winhub/tree/2.0), which runs Windows programs on Android. WinHub is licensed under the GPL-3.0, so here is the source of what we changed and added (December 2026):

| | |
|---|---|
| `one/src` | Our own code in the app: the first-start screen (`Setup`), the setup in the background (`Work`), the download (`Fetch`), graphics settings by chip (`Gpu`), the frame rate by the phone's heat (`Heat`), the phone's keyboard (`Keyboard`), a stand-in for picture buffers the phone refuses (`Buffers`), and `First`, which switches off WinHub's update notice and its start-up ping |
| `one/stubs` | The outlines of the WinHub classes our code calls, only to compile against |
| `one/build.py`, `one/axml.py` | Puts the app together from WinHub's official APK: adds our code, rewrites the manifest (own package name, our screen as the only way in, fewer permissions), and swaps the name, icon and covers |
| `one/raw` | The lists of files the app downloads |

WinHub's own code is used as it was released. Of the parts it downloads, the app changes a few bytes on the phone (in `Work`): Wine's `crypt32.so` closed every certificate file twice, which could end the game while it starts, and DXVK's frame limit kept a processor core busy. Its source is at the [`2.0` tag](https://github.com/winhub-emu/winhub/tree/2.0) (commit `b43fa80`), with the [licences of everything in it](https://github.com/winhub-emu/winhub/blob/2.0/THIRD-PARTY-LICENSES.md).

The private server (`assets/jjkpp/phantom.zip` in the APK) is a separate program that runs beside the game inside Windows. It isn't part of WinHub and its source isn't here. It comes with [Python](https://www.python.org/) (PSF licence), [NumPy](https://numpy.org/) (BSD), [PyCryptodome](https://www.pycryptodome.org/) (BSD, public domain), [python-lz4](https://github.com/python-lz4/python-lz4) (BSD) and [pefile](https://github.com/erocarrera/pefile) (MIT); their licence texts are in `licences`.

## Building

`python one/build.py` needs Python 3.12 with Pillow, a JDK, the Android SDK (build tools 36) and `xz` for Java; the paths are at the top of the file. It also expects these beside `one`, which are not in here:

- `work/winhub/winhub-2.0-standard.apk`: WinHub's official APK
- `work/phone`: what goes beside the game (the private server)
- `jjkpp/icon.png`, `jjkpp/res/mipmap-xxxhdpi/art.png`: pictures for the icon
- `jjkpp/jjkpp.keystore`, `jjkpp/keystore-pass.txt`: a signing key of your own and its password

## Licence

[GPL-3.0](LICENSE) for the code in this repository. The game, its pictures and its names belong to their owners.
