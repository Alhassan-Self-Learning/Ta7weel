# 0023: Songs on SoundCloud are saved as MP3

**Asked for by the project owner on 2026-12-25.** A link to one public song opens the same sheet as the posts of [0022](0022-link-downloads.md), and one tap saves it as an MP3. Everything decided there counts here too: yt-dlp in its own process, one door to the internet, no accounts, no cookies, the switch in `platforms.json`. So do its risks. The terms of SoundCloud allow a download only where the artist offers it, and it can stop working whenever the site changes.

**Spotify is out.** Every song there is copy-protected, and Ta7weel does not break that.

**What is not saved.** Songs with copy protection, and songs for paying listeners. Of those SoundCloud gives everybody else a sample of 30 seconds. yt-dlp marks it, and Ta7weel refuses it, because nobody wants a sample under the name of the song. Links with a secret part at the end (`/s-…`) were meant for somebody and are not public, so they are refused too. Lists, albums and the pages of people get the hand-off.

**MP3 comes first, and is never encoded twice.** Where SoundCloud has the song as MP3, that file is saved as it is. An MP3 that comes in pieces needs no packing, because the pieces in a row are an MP3. SoundCloud has announced that it moves to AAC. So a song without an MP3 is loaded as AAC and converted on the phone, as the linked job that "download then convert" already is ([0016](0016-library-history-and-batch.md)). If the conversion fails, the AAC file is saved and Activity says so. The sheet names MP3 in both cases, and a size only where it is known.

**Short links.** The app of SoundCloud shares `on.soundcloud.com/…`, which yt-dlp does not know. `fetch.py` follows it through the same door, and looks where it ends before it asks yt-dlp. Only one song goes on.

**No title inside the file.** SoundCloud's files carry none, and Ta7weel adds none. The name of the file is the title of the song.

**Tried with real links** on 2026-12-25, with this script and yt-dlp 2026.12.12 on a PC at home, not in the app. Four of four public songs opened in about 5 seconds and downloaded in 8 to 14. SoundCloud offered none of them as MP3: three came as AAC with 160 kbit/s and one with 96. So in practice nearly every song is converted on the phone. A song that does not exist was refused as gone, and one of a large label as not available in this country. Not tried with real links: a copy-protected song, a sample of 30 seconds, and a short link from the app. Those are only proven with made-up answers.
