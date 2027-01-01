# LoxyOS Android 17 manifest

Use this repository with Google's `repo` tool. The manifest pins Loxy components to specific Git commits and fetches unchanged Android 17.0.0 r1 projects from AOSP. [LoxyOS project hub](https://github.com/kKekerem/loxy)

## Download the source

Use an x86-64 Linux host with the AOSP build dependencies. Google's current AOSP guidelines call for 400 GB of free disk space and 64 GB of RAM for a full checkout and build. In WSL 2, keep the source and build outputs on a Linux filesystem. [AOSP development requirements](https://source.android.com/docs/setup/start/requirements)

```bash
mkdir loxyos
cd loxyos
repo init -u https://github.com/kKekerem/loxyos.git -b main --depth=1
repo sync -c -j4
bash .repo/manifests/apply-patches.sh
```

The last command applies the LoxyOS changes to AOSP projects that have no repository of their own. They are stored as one patch per project in `patches/`. Running it again is safe: projects that already have their patch are skipped.

The shallow checkout reduces the initial download. Each published Loxy repository exposes its source history separately. To record the commits in your checkout, run `repo manifest -r -o loxyos-pinned.xml`.

## Build and run the x86-64 emulator

From the synced source directory, run these commands in Bash.

```bash
source build/envsetup.sh
lunch sdk_phone64_x86_64-trunk_staging-userdebug
m -j4
emulator -no-snapshot
```

The first build can take several hours. Run `m nothing` to check the build graph without generating system images. The built-in emulator uses the build outputs from the current lunch target. For emulator packaging, use `m emu_img_zip`. [AOSP build guide](https://source.android.com/docs/setup/build/building) · [Android Emulator images](https://source.android.com/docs/setup/test/avd)

## Redmi Note 8 Pro development

The optional `begonia.xml` manifest adds the Begonia device and MediaTek source dependencies. In a fresh directory, use the same download commands with `-m begonia.xml` added to `repo init`.

The physical-device target requires local copies of the matching vendor files in `vendor/redmi/begonia` and `vendor/redmi/begonia-ims`, the compatible kernel image, DTBs, DTBO and modules in `device/redmi/begonia-kernel`, and the two compatible `libion.so` prebuilts referenced by the device tree. The stock files and signing keys are excluded from the public repositories. A verified flashable Begonia release is pending.
