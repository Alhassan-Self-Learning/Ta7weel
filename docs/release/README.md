# Releasing Ta7weel

How a version gets from `main` to a phone. A person does every step that can't be taken back: making the key, approving its use, and publishing. Claude Code never publishes on its own.

| File | What it answers |
| --- | --- |
| [routes.md](routes.md) | Which ways there are to give the app to others, and what each one costs |
| [key.md](key.md) | How to make the signing key, keep it and give it to GitHub |
| [declarations.md](declarations.md) | What stores ask: permissions, data, content, and the points for a lawyer |
| [../privacy/](../privacy/) | The privacy policy. The app shows the same files |
| [fastlane/](../../fastlane/metadata/android) | Store texts and pictures in both languages |

## Before the first release

1. Do the phone check of Stage 13, and look at what it found.
2. The route is chosen: a free APK from GitHub, without an account. See [routes.md](routes.md).
3. Make the key and set up GitHub, see [key.md](key.md).
4. Answer the open questions below.
5. Let a lawyer look at the points in [declarations.md](declarations.md), or accept the risk in writing.

### Open questions

- **A public name and address.** The chosen route needs none. Accounts for developers and Google Play show a name and a contact address to everyone. Use an address made for the app, not a private one. The privacy policy names only the page for problems on GitHub until then.
- **An address in the requests.** Wikimedia [asks apps](https://foundation.wikimedia.org/wiki/Policy:Wikimedia_Foundation_User-Agent_Policy) to name a contact in every request. Ta7weel sends only its name and version. With an address or the page of this repository there, every server that a user downloads from sees it too. The place is `userAgent` in `WebClient.kt`.
- **Private reports about security.** GitHub can take them hidden from others: **Settings**, **Advanced Security**, **Private vulnerability reporting**. It is off.

## Each release

1. In `app/build.gradle.kts`, raise `versionCode` by at least one, and set `versionName`. Android refuses an update with a lower number.
2. Put the tag of the last release, such as `v1.0.0`, into `.github/previous-release.env`. The tests then update from it.
3. Write what is new into `fastlane/metadata/android/*/changelogs/<versionCode>.txt`, in both languages.
4. Look for new versions of FFmpeg, LibreOffice, PdfBox and Python (`python/`), and take the latest yt-dlp (`ytdlp` in `gradle/libs.versions.toml`, and its checksum). Most of their updates close holes that files can use.
5. Check the steps in [handoff-apps.md](../handoff-apps.md) with the apps of today.
6. Merge it, and wait until **Check** and **Release app** are green on `main`. The second installs the release app on five versions of Android, updates it from the last one, and runs the failure drills.
7. Open **Actions**, **Release**, **Run workflow**, and type the version. GitHub stops before it signs, and asks you to approve.
8. A draft appears under **Releases**. Only people who may write to the repository see it. Install its APK on a phone that has the last release, and check that settings, history and files are still there.
9. Publish the draft. For Google Play, upload the `.aab` of the same draft to the closed test first.

The draft holds:

| File | For whom |
| --- | --- |
| `Ta7weel-<version>.apk` | Phones, Android 10 or later, 64 bits |
| `Ta7weel-<version>.aab` | Google Play |
| `Ta7weel-<version>-licences.txt` | The notices of everything inside |
| `Ta7weel-<version>-mapping.txt.gz` | Reading crash reports. Keep it for every release |
| `ffmpeg-…-source.tar.xz` | The source of FFmpeg, which its licence asks for |
| `SHA256SUMS` | Checking the others |

`make_release.sh` builds these files without a key, and `sign_release.sh` signs them. To try both on a computer:

```bash
.github/scripts/make_release.sh /tmp/release
.github/scripts/sign_release.sh /tmp/release --test-key   # a public key, never give this app to anyone
```

## When a release is bad

Android does not go back to an older version, unless the user removes the app and loses settings and history. So going back is also an update:

1. Stop it from spreading. On GitHub, mark the release as **pre-release** and write what is wrong at its top. On Google Play, open the release and choose **Halt rollout**. Phones that have it already keep it.
2. If a platform or a host is the cause, `off` in `platforms.json` takes it out. That still needs an update, because Ta7weel loads nothing from the internet by itself.
3. `git revert` the change on `main`, or everything since the last good tag. Give it a **higher** `versionCode` than the bad one.
4. If the bad version changed the database, keep its schema and its migration. The old code can't open a newer database, and there is no migration back.
5. Release it like any other. The update test then starts from the bad version, because its tag is in `previous-release.env`.
6. Never delete a release or its tag, and never change its files. Others compare the checksums.

If the key was stolen, follow the end of [key.md](key.md) first.

## Reading a crash report

A user finds it in the settings and shares it on the page for problems. R8 made the names in it short. To get the real ones, take the mapping of the same version from the release:

```bash
gunzip Ta7weel-1.0.0-mapping.txt.gz
$ANDROID_HOME/cmdline-tools/latest/bin/retrace Ta7weel-1.0.0-mapping.txt report.txt
```

The report never has the text of the error, because that can name a file.

## Test versions and the release

The APKs of the stages are another app for Android, `com.ta7weel.app.debug`. The release installs beside them and does not take over their history. Remove the test version when the release works. Its finished files stay on the phone.
