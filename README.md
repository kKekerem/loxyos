# LoxyOS

LoxyOS is an Android 17 system with its own interface: its own glass, motion, icons, lock screen, control center, settings and apps. This is the main repository of the project. Everything LoxyOS changes or adds in Android is here, with the whole history of the work.

*Türkçe: LoxyOS'un tek ana deposu burası. Bütün kod, bütün geçmiş ve kurulum burada; aşağıdaki üç komut gereken her şeyi indirir ve derler.*

## Get everything and build it

```bash
git clone https://github.com/kKekerem/loxyos.git
cd loxyos
./setup.sh
./build.sh
```

`setup.sh` downloads Android 17 (`android-17.0.0_r1`) from Google into `aosp/` and puts LoxyOS on top of it. `build.sh` builds the system for the Android emulator. For the Redmi Note 8 Pro, use `./setup.sh begonia`.

You need an x86-64 Linux computer (WSL 2 works) with about 400 GB of free space and, as Google recommends, 64 GB of memory. The packages Android needs are listed in the [AOSP setup guide](https://source.android.com/docs/setup/start/requirements). To keep the source somewhere else, set `LOXY_TREE=/path` for both commands.

To update later:

```bash
git pull
./setup.sh
./build.sh
```

Android is not downloaded again, and only the files that changed in LoxyOS are copied.

## What is where

| Folder | What it is |
| --- | --- |
| `src/vendor/loxy` | LoxyOS itself: the shared parts, glass, drawings, sounds, services and apps |
| `src/frameworks/base` | Android's framework and the system interface: lock screen, control center, notifications, motion |
| `src/packages/apps/Settings` | Settings and the Loxy UI pages |
| `src/packages/apps/Launcher3` | The home screen |
| `src/packages/inputmethods/LatinIME` | The keyboard |
| `src/device/redmi/begonia` | Redmi Note 8 Pro |
| the rest of `src` | Smaller changes, each in its place in the Android source tree |
| `REMOVED` | Android files LoxyOS leaves out |

`src` holds every file that differs from Android 17, whole and under the same path as in the source tree. So the history of this repository is the history of LoxyOS: each commit shows what one piece of work changed, in every part of the system.

## What is not here

Signing keys, Google's apps and other makers' ready-made files are not in this repository. The Redmi Note 8 Pro also needs these files of its maker in the source tree before it can be built:

- the vendor files in `vendor/redmi/begonia` and `vendor/redmi/begonia-ims`
- the kernel image, device trees and modules in `device/redmi/begonia-kernel`
- the two `libion.so` libraries named in the device tree

There is no ready-made image to install yet.

## Contributing

LoxyOS is developed in the open in **[loxyos-beta](https://github.com/kKekerem/loxyos-beta)**. Open pull requests there: the people who work on it decide together what goes in, and the owner of the project takes what proves itself over to this repository.

Have an idea, or found a bug? [Write it in the beta's issues](https://github.com/kKekerem/loxyos-beta/issues/new/choose). You do not need to be a developer for that.

*Türkçe: Önerini ve bulduğun hatayı beta deposunun Issues (Sorunlar) kısmına yaz, kod değişikliği için de PR'ı orada aç.*

## Licence

LoxyOS's own code is under the [Apache License 2.0](LICENSE). Files that come from Android and other projects keep their own licences, which are in the files or next to them.
