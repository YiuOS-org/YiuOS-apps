# CGV: the Chromium part

CGV (ChromeGeckoView) is YiuOS' Browser on two engines. GeckoView shows every page; our own Chromium steps in only for a page that does not work there, or when you choose it for a site. The two engines stay separate: they cannot be merged into one.

This folder makes the Chromium part: the plain, current Chromium from its makers with our changes. It is not Android's WebView and not Chrome.

**State:** the changes fit Chromium 159 (`check.py`). **Nothing has been built or run yet.** The first build makes a small trial app to show that the engine works on our phones. Browser is ready for it: the choice per site, the way back and the settings are built and tested (`TwoScreens.kt`, `BrowserModel.kt`). They show themselves once `BrowserApp.second` gives a frame drawn by this engine; until then nobody sees them.

| File | What it is |
|---|---|
| `VERSION` | The Chromium version we use |
| `patches/` | Our changes, one per file, in order. Each names its maker |
| `switches.txt` | What we turn on and off in Chromium without changing its code |
| `args.gn` | Build settings: for 64-bit phones, no Google keys, no reports |
| `check.py` | Do our changes fit a version? Takes seconds |
| `build.sh`, `build.cmd` | Build it on Linux, or on Windows through its Linux (WSL) |

## Building on Windows 11

You need 130 GB free on drive C, 32 GB of memory and a good connection (about 40 GB to fetch the first time).

1. Turn off sleep while plugged in: Settings → System → Power.
2. Get this repository. "Code → Download ZIP" is fine; unpack it.
3. Start `cgv\build.cmd`. The first time it installs Ubuntu and may want a restart. Start it again afterwards.
4. It asks once for the Linux password you chose. Then it runs for many hours. You can stop it; starting it again goes on from there.
5. The app is in `cgv\out`.

If you already have a file `.wslconfig` in your user folder, it is left alone; make sure it gives Linux at least 16 GB, better 28 GB.

## Security updates

Chromium gets a new stable version with security fixes about every week or two. `python3 cgv/check.py --latest` says whether our changes fit it. If they do: write the new version into `VERSION` and build again. If not, the changes it names must be moved by hand first. A browser engine that is not updated is dangerous, so if we ever fall behind for long, Browser should stop offering the Chromium part.

## Privacy

The trial app has no Google keys, accounts, sync, reports or Safe Browsing. It opens an empty page. Pages never get your place, sensors or NFC. Building it fetches Chromium's code and tools from Google's servers; the phones have nothing to do with that. What the app contacts by itself still has to be measured on a phone.

## Licence

This folder is under the GPL version 3 (`LICENSE`), because most changes come from [Cromite](https://github.com/uazo/cromite), which builds on Bromite. Chromium itself has its own, freer licences. The other apps are not affected. Once Browser contains this part, Browser is under the GPL version 3 as well.
