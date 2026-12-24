# The signing key

Android accepts an update only if it is signed with the key of the app that is already installed. Whoever has the key can make an app that phones take for Ta7weel. If it is lost, nobody can update anymore: users have to remove the app and install a new one.

So the owner makes the key on their own computer. It never goes into the repository, a chat, an email or an issue, and Claude Code never needs to see it.

## 1. Make it

`keytool` comes with Android Studio and with every Java. On Windows, in PowerShell, in a folder that is **not** the project:

```powershell
& "C:\Program Files\Android\Android Studio\jbr\bin\keytool.exe" -genkeypair -v `
  -keystore ta7weel-release.p12 -storetype PKCS12 -alias ta7weel `
  -keyalg RSA -keysize 4096 -validity 10950 -dname "CN=Ta7weel"
```

It asks for a password. Take a new long one from a password manager. The name in the certificate is public in every APK, so `CN=Ta7weel` keeps your own name out of it.

## 2. Keep it

- One copy on a USB stick or disk that is not at the computer, and one in another place.
- The password in a password manager, not beside the file.
- The fingerprint, which is no secret: `keytool -list -v -keystore ta7weel-release.p12 -alias ta7weel`, the line `SHA256`. Whoever wants to check an APK compares it, and an account for developers would ask for it.

## 3. Give it to GitHub

In the repository: **Settings**, **Environments**, **New environment**, with the name `release`. There:

1. **Required reviewers**: tick it, add yourself, and save. This is free in a public repository. Leave **Prevent self-review** off if you are the only one.
2. **Deployment branches and tags**: **Selected branches**, and add `main`.
3. **Environment secrets**: add three.

| Name | Value |
| --- | --- |
| `TA7WEEL_KEYSTORE_BASE64` | What this puts on the clipboard: `[Convert]::ToBase64String([IO.File]::ReadAllBytes("$PWD\ta7weel-release.p12")) \| Set-Clipboard` |
| `TA7WEEL_KEYSTORE_PASSWORD` | The password |
| `TA7WEEL_KEY_ALIAS` | `ta7weel` |

Then copy something else, so that the key leaves the clipboard.

They have to be secrets of the **environment**, not of the repository. Then only the job that signs gets them, and only after you approved that run. It has no code of the app or of a library in it. `release.yml` stops when nobody has to approve.

**Without GitHub.** The key can also stay on the computer alone. Download the build of the job **Build without the key**, and run `sign_release.sh` there with the three variables that it names.

## Google Play

Google Play signs what it gives to phones. When you create the app there, choose **Use a different key** and upload this one. Then an APK from GitHub and the app from Google Play can update each other. With a key that Google makes, they can't, and this can't be changed later.

## If someone else may have it

1. Delete the three secrets, and stop publishing with this key.
2. Say so publicly, on the page of releases.
3. On Google Play, ask for a new key in **App signing**. For the APK, `apksigner rotate` makes a proof with the old key that the new one follows it. Sign with both and `--rotation-min-sdk-version 29`, and phones take the update.
