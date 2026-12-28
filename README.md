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
| `phone` | Calls, contacts and blocked callers. It has no internet permission |
| `messages` | Texts and picture messages, codes, and a warning about links that are not what they say. It has no internet permission |
| `recorder` | Records, marks, cuts and shares. Writes down what is said and reads texts aloud, all on the phone. It has no internet permission |
| `files` | Finds, moves, zips, signs and locks files, looks inside documents, and frees space. It has no internet permission |
| `gallery` | Photos and videos, albums, search, editing, a locked album, and sharing without the place. If you want, it finds people and connects them with your contacts, all on the phone. It has no internet permission |
| `camera` | Photos, portraits, night, video, slow motion, panoramas and documents. It reads codes and shows a link before it opens. Photos stay on the phone: it has no internet permission |
| `music` | The songs and spoken books on the phone: lists, words that follow the song, speed, an equalizer, a sleep timer and one loudness for all. It has no internet permission |
| `shared` | The look all apps share |

## Build

Open the folder in Android Studio, or run `./gradlew testDebugUnitTest assembleDebug`. The apps end up in `*/build/outputs/apk/debug/`.

The first build of Recorder downloads whisper.cpp and a model for speech (60 MB) and checks both against a fixed SHA-256. It needs the NDK and CMake, which Android Studio and Gradle fetch by themselves.

The first build of Gallery downloads three small models of the OpenCV Zoo (14 MB) and checks them the same way. Camera downloads one that finds people (0.5 MB).

The Store takes two public settings in `gradle.properties`:

- `yiu.makerKey`: the fingerprint of the maker's list. Without it, that list stays hidden.
- `yiu.gitHubApp`: the client ID of a GitHub OAuth App with the device flow on. Without it, signing in stays hidden.

`YIU_LIVE=1 ./gradlew :store:testDebugUnitTest --tests '*LiveTest'` tries the Store with the real lists.

Test pictures of the screens are in `*/build/screens/`.

## Licences

The sounds of the Clock were made for it. Its map is drawn from Natural Earth (public domain). Dates and calendar files follow the open standards iCalendar and CalDAV. Recorder uses whisper.cpp and a model of OpenAI Whisper (MIT License, see `recorder/src/main/assets/licences.txt`). Files reads PDF documents with PDFBox-Android (Apache License 2.0) and can use the Shizuku API (MIT License). Gallery finds faces with YuNet (MIT License), knows them again with SFace and names things with MobileNetV2 (both Apache License 2.0), all from the OpenCV Zoo, run by ONNX Runtime (MIT License). The names of places come from [GeoNames](https://www.geonames.org) (CC BY 4.0). Videos and what is written in photos are handled by AndroidX Media3 and ExifInterface (Apache License 2.0). Camera is built on CameraX, reads codes with ZXing and finds people with the Selfie Segmentation model of MediaPipe (all Apache License 2.0). Music plays with AndroidX Media3 (Apache License 2.0). The font is Figtree (SIL Open Font License, see `shared/licenses`).
