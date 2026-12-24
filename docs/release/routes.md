# Ways to give the app to others

Checked on 24 December 2026 in Google's [pages about developer verification](https://developer.android.com/developer-verification) and its [questions and answers](https://developer.android.com/developer-verification/guides/faq). These rules change often, so read them again before you decide.

| Route | Costs | Asks for | Who can install it |
| --- | --- | --- | --- |
| 1. Limited distribution account and the APK from GitHub | Nothing | Google Account, name and address for a payments profile, no identity card | Up to 50 devices that you allow, one by one with a link or QR code |
| **2. APK from GitHub without any account. Chosen for 1.0 on 24 December 2026** | Nothing | Nothing | Everyone, until the new rule reaches their country. After that anyone by cable (ADB), or without a cable anyone who switches it on once: developer options, a restart and a wait of 24 hours |
| 3. Full account for developers, and the APK | 25 US dollars, once | Proof of who you are | Everyone |
| 4. Google Play | 25 US dollars, once | Proof of who you are, and for a new personal account a closed test with at least 12 people for 14 days without a break | Everyone |

**Google Play is no route any more** since Ta7weel downloads from closed platforms ([0022](../decisions/0022-link-downloads.md)).

Nothing has to be paid for 1.0. The owner chose route 2. Route 1 stays open for later. It is free too, needs no identity card, and spares 50 allowed devices the switch. It is only for apps that earn no money, as Ta7weel. Google lets such an account grow into a full one, but not back.

Since 30 September 2026, some app stores in Brazil, Indonesia, Singapore and Thailand refuse apps whose developer is not registered. An APK from a website is not part of that yet. In 2027 the rule comes to all countries and to every APK. Until then, one installs as before, after Android's own warning about unknown sources.

## Route 2, step by step

1. Make the key and set up GitHub, see [key.md](key.md).
2. Start the release and try its APK on your phone, see [README.md](README.md).
3. Publish the draft, and send people the address of its page: `https://github.com/Alhassan-Self-Learning/Ta7weel/releases`.
4. Tell them that Android asks once whether the browser or file manager may install apps, and that updates come from the same page. The app does not look for updates, because the only thing it loads by itself is yt-dlp.
5. Before 2027, read again what Google's rule asks for in Oman. Once it counts there, updates need the switch as well, also for people who have the app already. A free limited account before that date spares 50 devices this, and a full account everyone.

## Route 1, step by step

1. Make the key first, see [key.md](key.md).
2. Open the [Android Developer Console](https://developer.android.com/developer-verification/guides/android-developer-console) with the Google Account that shall own the app. It needs verification in two steps.
3. Choose **limited distribution**, and fill in the profile. Others don't see the email address of a limited account.
4. Register the package `com.ta7weel.app` with the SHA-256 of the certificate from [key.md](key.md).
5. Allow the phones, with the link or the QR code.
6. Release, see [README.md](README.md), and send the page of the release.

## Closed test

Useful on every route, and Google Play asks for it. 12 to 20 people, with at least one Samsung and one phone with Android 10, because neither was ever tested with a real phone. Ask each of them to, over two weeks:

1. Install the app, and share three photos to it from the gallery.
2. Convert a video, lock the phone, and look at the result later.
3. Download something from a direct link, and go through a tunnel or switch the Wi-Fi off in between.
4. Open an Office document as PDF.
5. Install the update of the second week, and check that settings, history and files are still there.
6. Report what was strange, in the settings under **Report a problem**. It needs an account on GitHub, so give them another way too, such as a group chat.

On Google Play, all 12 have to stay in the test for 14 days without a break. Whoever leaves and comes back starts again.
