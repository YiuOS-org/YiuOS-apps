# YiuOS apps

The apps that come with [YiuOS](https://github.com/YiuOS-org/YiuOS). They also run on other phones with Android 10 or newer. No Google services, no tracking.

| Folder | What it is |
|---|---|
| `store` | Finds, installs and updates apps from F-Droid, IzzyOnDroid, GitHub and the maker of YiuOS |
| `home` | The home screen |
| `notes` | Notes and checklists with reminders. It has no internet permission |
| `calculator` | Sums, units, bills and a history. It asks for no permission at all |
| `clock` | Alarms, sleep, world clock, stopwatch and timers. It uses the internet only for the weather, and only after you say yes |
| `calendar` | Events, to-dos and birthdays, holidays worked out on the phone. It uses the internet only for calendars on your own server or at an address, if you add one |
| `contacts` | People, groups, birthdays, name days and who to call again. It keeps contacts that no other app can read, puts doubles together and says which apps read your contacts. It has no internet permission |
| `documents` | Opens PDF, Word, Excel, OpenDocument, books (EPUB) and text, and reads them aloud. It fills in forms, signs, marks, moves and joins pages, and finds words inside all documents, also in scans. Your papers stay behind a PIN, and it tells you before one runs out. Word and Excel files are for reading only. It has no internet permission |
| `phone` | Calls and blocked callers, and contacts if the app Contacts is not there. It has no internet permission |
| `messages` | Texts and picture messages, codes, and a warning about links that are not what they say. It has no internet permission |
| `recorder` | Records, marks, cuts and shares. Writes down what is said and reads texts aloud, all on the phone. It has no internet permission |
| `files` | Finds, moves, zips, signs and locks files, looks inside documents, and frees space. It has no internet permission |
| `gallery` | Photos and videos, albums, search, editing, a locked album, and sharing without the place. If you want, it finds people and connects them with your contacts, all on the phone. It has no internet permission |
| `camera` | Photos, portraits, night, video, slow motion, panoramas and documents. It reads codes and shows a link before it opens. Photos stay on the phone: it has no internet permission |
| `music` | The songs and spoken books on the phone: lists, words that follow the song, speed, an equalizer, a sleep timer and one loudness for all. It has no internet permission |
| `browser` | Pages without ads, trackers and cookie questions, a reading view, pages for offline, and private pages that leave nothing behind. Nothing you do is sent to us or to Google |
| `cgv` | Our own Chromium, the second engine for Browser. In preparation, not in any app yet. This folder is under the GPL version 3 |
| `weather` | One sentence on what to take with you, rain by the hour, several places, notices and widgets. It sends only a rough place to Open-Meteo.com, without account or key |
| `shared` | The look all apps share |

## Build

Open the folder in Android Studio, or run `./gradlew testDebugUnitTest assembleDebug`. The apps end up in `*/build/outputs/apk/debug/`.

The first build of Recorder downloads whisper.cpp and a model for speech (60 MB) and checks both against a fixed SHA-256. It needs the NDK and CMake, which Android Studio and Gradle fetch by themselves.

The first build of Gallery downloads three small models of the OpenCV Zoo (14 MB) and checks them the same way. Camera downloads one that finds people (0.5 MB).

Browser carries the block lists in `browser/lists` in a sorted form. After changing them, run its tests once: they write the sorted form anew.

The Store takes two public settings in `gradle.properties`:

- `yiu.makerKey`: the fingerprint of the maker's list. Without it, that list stays hidden.
- `yiu.gitHubApp`: the client ID of a GitHub OAuth App with the device flow on. Without it, signing in stays hidden.

`YIU_LIVE=1 ./gradlew :store:testDebugUnitTest --tests '*LiveTest'` tries the Store with the real lists.

Test pictures of the screens are in `*/build/screens/`.

## What Browser contacts

The sites you open, and nothing of ours or of Google. The engine's reports, tests, place service, push service and checks of the network are off (see `Quiet.kt`). By itself, Browser still asks:

- Mozilla (`firefox.settings.services.mozilla.com` and its files) for security settings: withdrawn certificates, unsafe extensions and lists of trackers.
- The makers of the block lists for newer lists, every four days over Wi-Fi.
- The search you chose, when you search.
- Mozilla (`addons.mozilla.org`) for extensions: its list while "Get more" is open, the words you look for there, and once a day over Wi-Fi whether yours have a newer version. For that it hears which extensions you have. Without extensions it is not asked.
- Mozilla for the two languages of a translation, once, after you tap Translate or if you chose "always" for a language (then only over Wi-Fi). The page itself is translated on the phone and is sent to nobody.

Passwords, and your name and address for forms, stay on the phone. They are locked with a key that only the phone holds and are never sent anywhere. The web engine sees a password only after you chose to fill it in, and private pages never save one.

If you choose Quad9, Mullvad or a service of your own under "Hide the names of sites from my provider", that service is asked for the address of each site. Without a choice, your internet provider does it, as always.

What an extension itself contacts is up to its maker. Browser shows its rights before it is added, and never lets it send reports about use.

The built-in helper in `browser/src/main/assets/guard` blocks requests, says no to cookie questions and finds the text of an article. It talks only to the app. Raise the version in its `manifest.json` after each change, or phones keep the old one.

For a simulated phone, build with `-Pabi=x86_64`.

## Licences

The sounds of the Clock were made for it. Its map is drawn from Natural Earth (public domain). Dates and calendar files follow the open standards iCalendar and CalDAV. Recorder uses whisper.cpp and a model of OpenAI Whisper (MIT License, see `recorder/src/main/assets/licences.txt`). Files reads PDF documents with PDFBox-Android (Apache License 2.0) and can use the Shizuku API (MIT License). Documents changes PDF files with PDFBox-Android and reads scans with Tesseract and its Greek and English models, through Tesseract4Android (all Apache License 2.0), with Leptonica (BSD 2-Clause License). Gallery finds faces with YuNet (MIT License), knows them again with SFace and names things with MobileNetV2 (both Apache License 2.0), all from the OpenCV Zoo, run by ONNX Runtime (MIT License). The names of places come from [GeoNames](https://www.geonames.org) (CC BY 4.0). Videos and what is written in photos are handled by AndroidX Media3 and ExifInterface (Apache License 2.0). Camera is built on CameraX, reads codes with ZXing and finds people with the Selfie Segmentation model of MediaPipe (all Apache License 2.0). Music plays with AndroidX Media3 (Apache License 2.0). The font is Figtree (SIL Open Font License, see `shared/licenses`). Browser draws pages with GeckoView by Mozilla (Mozilla Public License 2.0, [source](https://hg.mozilla.org/mozilla-unified)), unchanged and without Google's library for passkeys. Some of its parts are under the LGPL and other open licences, listed in its source. YiuOS Browser is not Firefox and not made by Mozilla. Its reading view uses Readability by Mozilla (Apache License 2.0). Its block lists are [EasyList and EasyPrivacy](https://easylist.to) (CC BY-SA 3.0), EasyList Cookie (CC BY 3.0) and the [Greek AdBlock Filter](https://www.void.gr/kargig/) by Leonidas Kargiotakis (CC BY-SA 4.0). The sorted forms of them stay under the same licences. Weather shows data by Open-Meteo.com (CC BY 4.0), with air and pollen by the Copernicus Atmosphere Monitoring Service, and names of places by GeoNames (CC BY 4.0).
