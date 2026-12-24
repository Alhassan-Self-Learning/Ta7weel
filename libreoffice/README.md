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
Mozilla Public License 2.0. Its `LICENSE` and `NOTICE` files travel with every build and are in the app as
`libreoffice-parts.txt`, see `feature/settings/src/main/assets/licenses/`. LibreOffice checks the
libraries it downloads against its own list of checksums.

## How it gets into the app

1. When a build has finished, put the number of its run and the next revision into
   `.github/libreoffice-release.env`. `publish-libreoffice.yml` copies the two files into a release of this
   repository. Never replace a published file, count the revision up.
2. Set `libreoffice` in `gradle/libs.versions.toml` to that revision, and the three checksums in
   `gradle/verification-metadata.xml` (the release lists them in `SHA256SUMS`).
3. `:engine:office` packs the library for one kind of processor, `arm64-v8a` for phones. For the usual emulators
   build with `-PlibreOfficeProcessor=x86_64`. An app without the right library works, and offers no PDF
   for Office files.

## A new release

Watch [LibreOffice's security page](https://www.libreoffice.org/about-us/security/advisories/). Change the
tag and the commit in `versions.env`, then let the workflow build it.
