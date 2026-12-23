# LibreOffice for Ta7weel

Builds the part of LibreOffice that turns Office files into PDF on the phone. Why it is here:
[`docs/decisions/0017`](../docs/decisions/0017-office-documents.md).

- `versions.env`: the release, as the commit of its tag, and the Android tools.
- `configure.options`: what is switched off. No network, no macros, no rare formats.
- `patches/`: our changes to the source, each with its reason.
- `build.sh`: does everything, `build.sh <folder> <arm64-v8a or x86_64> [seconds]`. It needs Linux, 40 GB of
  free disk and several hours. Stopped halfway, it goes on where it was.

Nobody needs to run it by hand. `.github/workflows/libreoffice.yml` runs it when a file in this
folder changes. One run on GitHub may take six hours at most, so it works in up to three parts, and
hands the finished files on in between.

The source is the unchanged release from LibreOffice, plus the files in `patches/`. LibreOffice is under the
Mozilla Public License 2.0. Its `LICENSE` and `NOTICE` files travel with every build. LibreOffice checks the
libraries it downloads against its own list of checksums.

## A new release

Watch [LibreOffice's security page](https://www.libreoffice.org/about-us/security/advisories/). Change the
tag and the commit in `versions.env`, then let the workflow build it.
