# YiuOS apps

The apps that come with [YiuOS](https://github.com/YiuOS-org/YiuOS). They also run on other phones with Android 10 or newer. No Google services, no tracking.

| Folder | What it is |
|---|---|
| `store` | Finds, installs and updates apps from F-Droid, IzzyOnDroid, GitHub and the maker of YiuOS |
| `home` | The home screen |
| `notes` | Notes and checklists with reminders. It has no internet permission |
| `calculator` | Sums, units, bills and a history. It asks for no permission at all |
| `clock` | Alarms, sleep, world clock, stopwatch and timers. It uses the internet only for the weather, and only after you say yes |
| `shared` | The look all apps share |

## Build

Open the folder in Android Studio, or run `./gradlew testDebugUnitTest assembleDebug`. The apps end up in `*/build/outputs/apk/debug/`.

The Store takes two public settings in `gradle.properties`:

- `yiu.makerKey`: the fingerprint of the maker's list. Without it, that list stays hidden.
- `yiu.gitHubApp`: the client ID of a GitHub OAuth App with the device flow on. Without it, signing in stays hidden.

`YIU_LIVE=1 ./gradlew :store:testDebugUnitTest --tests '*LiveTest'` tries the Store with the real lists.

Test pictures of the screens are in `*/build/screens/`.

## Licences

The sounds of the Clock were made for it. Its map is drawn from Natural Earth (public domain). The font is Figtree (SIL Open Font License, see `shared/licenses`).
