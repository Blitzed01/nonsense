# OPS extractor

One web page that opens OnePlus `.ops` firmware and saves files out of it, on a phone or a computer. The firmware is read in place, so files of several GB work, and nothing is uploaded.

## Use

1. Open `ops-extractor/index.html` in a browser.
2. Choose the original `.ops` file, not the pieces of a split ZIP.
3. Save what you need:
   - **Design kit**: the layouts, colours, icons and fonts of the notification dropdown (the SystemUI app), in ZIPs under 9 MB.
   - **Whole app**: the SystemUI APK unchanged, in one file or in pieces under 9 MB.
   - **Any file or folder**, by browsing or searching.
   - **Partition images**, as stored in the firmware or taken out of `super`.

If something is missing, **Copy report** lists what was found.

## What it reads

| Layer | Support |
| --- | --- |
| `.ops` index | keys mbox4, mbox5 and mbox6; with any other key, or with the end of the file missing, partitions are found by searching |
| Images | Android sparse images, whole or split; raw images, whole or cut by start sector |
| `super` | logical partitions (LP metadata 10.x) |
| File systems | ext4 and ext2/3; EROFS, uncompressed or LZ4 |

It also opens `super.img`, single partition images and SystemUI APKs directly.

## Also here

[Cyber Dropdown](cyberdrop/README.md): an Android app that uses the design kit to put the Cyberpunk-edition dropdown in place of the phone's own.

## Credit

The index decryption (constants and key schedule) is ported from [oppo_decrypt](https://github.com/bkerler/oppo_decrypt), © B. Kerler 2019-2022, MIT License. The notice is in the page's source.
