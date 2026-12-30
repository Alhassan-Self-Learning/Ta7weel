"""Asks yt-dlp what is behind a link, or lets it download that. One run does one of the two.

Ta7weel starts this in a process of its own. The first line of the input is the order, as JSON. The input then stays
open for as long as Ta7weel wants the answer, so this ends by itself when the app is gone. Every line of the output is
one event, as JSON:

  {"event": "found", ...}      what is behind the link
  {"event": "progress", ...}   how far a download is
  {"event": "alive"}           it still works on it, for Ta7weel to know that it is not stuck
  {"event": "done", ...}       the files of a finished download
  {"event": "problem", ...}    why there is none, with a kind that Ta7weel knows

yt-dlp can be replaced by a newer one at any time. So only what its documentation describes is used here.
"""

import json
import os
import re
import sys
import threading
import time
import urllib.parse

MAX_ITEMS = 50
TRIES = 4
KNOCKS = 3
# How often one run asks for new addresses because the site sends too slowly. After that it is the connection.
SLOW_TRIES = 2
SLOW_BYTES = 50_000
SLOW_SECONDS = 20
# Less than this is no reason to believe that the next try gets further.
ONE_PIECE = 64 * 1024
PICTURE = 'picture'
SOUND = 'sound'
COMPLETE = 'complete'
PHOTO = 'photo'

# Kilobits a second, where a site does not say how large the sound is.
USUAL_SOUND = 128

# After these, asking the site in another way would only take longer.
FINAL = ('full', 'live', 'refused', 'elsewhere', 'several')

# Names of the parts of yt-dlp that may answer. The one for unknown web pages is not among them, and neither are
# searches, channels and anything else that is more than one post.
EXTRACTORS = {
    'youtube': ['youtube', 'youtube:clip'],
    'tiktok': ['tiktok', 'vm.tiktok'],
    'instagram': ['instagram'],
    'x': ['twitter', 'twitter:amplify', 'twitter:broadcast', 'twitter:card', 'twitter:shortener'],
    'soundcloud': ['soundcloud'],
}

# One song of SoundCloud. Its lists and the pages of its people look alike, with one of these words in second place.
SONG = re.compile(r'/[\w-]+/(?!(?:tracks|popular-tracks|toptracks|albums|sets|reposts|likes|spotlight|comments|followers'
                  r'|following|recommended)(?:/|$))[\w-]+/?')

# The first pattern that fits decides, so the narrow ones come first.
REASONS = [(kind, re.compile(pattern, re.IGNORECASE)) for kind, pattern in [
    ('busy', r'not a bot|rate.?limit|too many requests|HTTP Error 429|IP address is blocked|captcha'),
    ('protected', r'\bDRM\b'),
    ('live', r'live event will begin|premieres in|livestream|is live|not started yet|broadcast'),
    ('empty', r'no video could be found|there is no video|is not a video|no media|no video formats found!?$'),
    ('country', r'geo.?restrict|in your country|from your location|available from your'),
    ('private', r'\bprivate\b|\blog.?in\b|sign in|cookies|not authorized|protected tweet|members|follow this account'
                r'|age.?restrict|inappropriate|\bpremium\b|comfortable for some audiences|\bpurchase\b|\brent\b'),
    ('gone', r'removed|deleted|unavailable|not available|does not exist|no longer|terminated|suspended'
             r'|HTTP Error 404|HTTP Error 410|status code 10\d{3}'),
]]

output_lock = threading.Lock()


def say(event, **facts):
    line = json.dumps({'event': event, **facts}, ensure_ascii=True)
    with output_lock:
        sys.__stdout__.write(line + '\n')
        sys.__stdout__.flush()


class Quiet:
    """Takes what yt-dlp would print. The last lines help to understand a fault, and never leave the phone."""

    def __init__(self):
        self.lines = []
        self.warnings = []
        self.spoken = 0

    def debug(self, message):
        self.lines = [*self.lines[-40:], message]
        if time.monotonic() - self.spoken > 5:
            self.spoken = time.monotonic()
            say('alive')

    info = error = debug

    def warning(self, message):
        self.debug(message)
        self.warnings.append(message)


def end_with_the_app():
    """Whoever gave the order is gone when the input ends."""
    def wait():
        while sys.stdin.buffer.read(1024):
            pass
        os._exit(3)
    threading.Thread(target=wait, daemon=True).start()


def number(value):
    return int(value) if isinstance(value, (int, float)) and value > 0 else None


def text(value, longest=300):
    return value.strip()[:longest] or None if isinstance(value, str) else None


# Choosing


def usable(formats):
    """What can be saved as it is: no protected files, and no pictures out of a storyboard."""
    known = [described(f) for f in formats or [] if f.get('url') and not f.get('has_drm')
             and str(f.get('protocol', '')).startswith(('http', 'm3u8')) and f.get('ext') != 'mhtml']
    # TikTok adds the song that a post uses. In a video somebody may well speak over it, so that is not its sound.
    song = [f for f in known if f.get('format_id') == 'audio' or 'Music track' in str(f.get('format_note'))]
    return [f for f in known if f not in song] if any(has(f, 'vcodec') for f in known) else known


def described(f):
    """A piece of a DASH list holds the picture or the sound, and never both. Not every list says so by its codecs."""
    if not str(f.get('container') or '').endswith('_dash'):
        return f
    note = str(f.get('format_note') or '')
    if note.startswith('DASH video') and not f.get('acodec'):
        return {**f, 'acodec': 'none'}
    if note.startswith('DASH audio') and not f.get('vcodec'):
        return {**f, 'vcodec': 'none'}
    return f


def has(f, what):
    """What yt-dlp does not know about a file is probably in it. A missing part it calls 'none'."""
    return f.get(what) != 'none'


def lines_of(f):
    """1080 for a video of 1920x1080, and for an upright one of 1080x1920 too."""
    sides = [s for s in (number(f.get('width')), number(f.get('height'))) if s]
    return min(sides) if sides else 0


def is_plain(f):
    """One ordinary file, which players and galleries open as it is. The others are pieces that were put in a row.
    An MP3 is nothing but small pieces in a row, so there it makes no difference."""
    return f.get('ext') == 'mp3' or f.get('protocol') in ('http', 'https') and not str(f.get('container') or '').endswith('_dash')


def rate(f):
    return f.get('tbr') or f.get('vbr') or f.get('abr') or 0


def picture_rank(f):
    """The better one is the larger. H.264 plays everywhere, and above its sizes AV1 and VP9 are all there is."""
    codec = str(f.get('vcodec') or '')
    # A site that does not say anything has always meant H.264.
    known = 3 if not codec or codec.startswith(('avc', 'h264')) else 2 if codec.startswith(('av01', 'vp9', 'vp09')) else 1
    # A mark in the picture is the platform's, and the file without it is the one of the author.
    clean = 0 if 'watermark' in str(f.get('format_note') or '').lower() else 1
    # A low rating by yt-dlp means that the file is known to be faulty.
    sound = 0 if (f.get('preference') or 0) < -9 else 1
    normal = 1 if (f.get('fps') or 30) <= 60 else 0
    plain = 1 if str(f.get('protocol')).startswith('http') else 0
    return sound, clean, known, normal, plain, rate(f)


def sound_rank(f):
    codec = str(f.get('acodec') or '')
    # SoundCloud says nothing about the codec of an MP3. Nobody has to convert that one.
    known = 2 if f.get('ext') == 'mp3' else 1 if codec.startswith(('mp4a', 'aac')) else 0
    whole = str(f.get('protocol')).startswith('http')
    # Dubbed versions have a lower number than the original. Files of unknown language have -1, or no number at all.
    language = f.get('language_preference')
    return -1 if language is None else language, known, f.get('quality') or 0, rate(f), whole


def best_sound(formats):
    alone = [f for f in formats if not has(f, 'vcodec') and has(f, 'acodec')]
    return max(alone, key=sound_rank, default=None)


def with_sound(formats):
    """The smallest video, to take the sound out of it. For sites that have no file with the sound alone."""
    # Moving pictures of X are silent, and only the missing name of a codec tells.
    whole = [f for f in formats if has(f, 'vcodec') and f.get('acodec') not in (None, 'none')]
    return min(whole, key=lambda f: (-picture_rank(f)[0], not is_plain(f), lines_of(f), rate(f)), default=None)


def pictures(formats):
    """For each number of lines the best way to get it, as one file or as two."""
    alone = best_sound(formats)
    found = [f for f in formats if has(f, 'vcodec')]
    # Some sites also list the picture of a video without its sound. It only counts when the sound is there too.
    if alone is None and any(has(f, 'acodec') for f in found):
        found = [f for f in found if has(f, 'acodec')]
    # The size of some files is not known. They are the last resort.
    found = [f for f in found if lines_of(f)] or found
    ways = {}
    for f in found:
        parts = [f] if has(f, 'acodec') or alone is None else [f, alone]
        rank = picture_rank(f)
        known = ways.get(lines_of(f))
        if known is None or rank > known[0]:
            ways[lines_of(f)] = (rank, parts)
    return {lines: parts for lines, (_, parts) in ways.items()}


def photo(entry):
    """The largest picture of a post that is a photo. Sites list it where a video has its preview."""
    known = [t for t in entry.get('thumbnails') or [] if t.get('url')]
    if not known:
        return None
    # yt-dlp puts the best one last, which decides where a site does not say how large they are.
    best = max(reversed(known), key=lambda t: (t.get('width') or 0) * (t.get('height') or 0))
    ending = re.search(r'\.(jpe?g|png|webp|heic)$', best['url'].split('?')[0], re.IGNORECASE)
    return {
        'format_id': PHOTO, 'url': best['url'], 'ext': ending[1].lower() if ending else 'jpg', 'protocol': 'https',
        'vcodec': 'none', 'acodec': 'none', 'width': best.get('width'), 'height': best.get('height'),
    }


def small_picture(entry):
    """SoundCloud lists the cover of a song in many sizes. The largest is as it was uploaded, far too large for a list."""
    return next((t.get('url') for t in entry.get('thumbnails') or [] if t.get('id') == 't300x300'), None)


def choose(formats, wanted):
    """The files for a choice: 'sound', 'photo', or a number of lines at most. An older choice can be gone by now."""
    formats = usable(formats)
    if wanted == PHOTO:
        return [f for f in formats if f.get('format_id') == PHOTO]
    if wanted == SOUND:
        sound = best_sound(formats) or with_sound(formats)
        return [sound] if sound else []
    ways = pictures(formats)
    if not ways:
        return []
    fitting = [lines for lines in ways if lines <= int(wanted)]
    return ways[max(fitting) if fitting else min(ways)]


def from_server(part, formats, turn):
    """The same file from another server. TikTok names two for each, and one can hang up while the other answers."""
    def file(f):
        return re.sub(r'-\d+$', '', str(f['format_id'])), f.get('filesize'), lines_of(f), rate(f)

    servers = {}
    for f in [part, *usable(formats)]:
        if file(f) == file(part):
            servers.setdefault(urllib.parse.urlsplit(f['url']).hostname, f)
    return list(servers.values())[turn % len(servers)]


def size(parts, seconds):
    """Null as soon as one part is unknown."""
    total = 0
    for f in parts:
        # X only names the most that a second can have, often three times what it has. yt-dlp makes a size of that too.
        is_most = '.twimg.com/' in f['url']
        known = number(f.get('filesize')) or (None if is_most else number(f.get('filesize_approx')))
        kilobits = rate(f) or (0 if has(f, 'vcodec') else USUAL_SOUND)
        if not known and seconds and kilobits and not is_most:
            known = int(kilobits * 125 * seconds)
        if not known:
            return None
        total += known
    return total


# What yt-dlp is told


def options(order, logger):
    site = order['site']
    return {
        'quiet': True,
        # A post without a video is no fault: it can be a photo. The reason then comes as a warning.
        'ignore_no_formats_error': True,
        'noprogress': True,
        'logger': logger,
        'color': 'never',
        'allowed_extractors': [f'^{re.escape(name)}$' for name in EXTRACTORS[site]],
        # Only the way through Ta7weel, which checks every address.
        'proxy': order.get('proxy') or '',
        'cachedir': order['cache'],
        'js_runtimes': {'quickjs': {'path': order['quickjs']}} if order.get('quickjs') else {},
        'extractor_args': {'youtube': {'player_client': [order['client']]}} if order.get('client') else {},
        'noplaylist': True,
        'playlist_items': f'1:{MAX_ITEMS}',
        # A site that says nothing for so long has usually forgotten the connection, and a new one gets an answer.
        'socket_timeout': 25 if order['task'] == 'look' else 15,
        # yt-dlp would wait for up to 4 MB at once. When a fast site gets slow, that looks like a standstill.
        'buffersize': 64 * 1024,
        'noresizebuffer': True,
        'extractor_retries': 1,
        # Few, because the next try of this script asks another server.
        'retries': 2,
        'fragment_retries': 5,
        'skip_unavailable_fragments': False,
        'hls_prefer_native': True,
        'fixup': 'never',
        'postprocessors': [],
        'updatetime': False,
        'windowsfilenames': True,
        'ignoreerrors': False,
        'writethumbnail': False,
    }


def flat(info):
    """Every post as a list, also one with a single video. An entry can be missing."""
    if info is None:
        return []
    entries = info.get('entries')
    if entries is None:
        return [info]
    return [e for entry in entries for e in flat(entry)]


class Refused(Exception):
    def __init__(self, kind, message=''):
        super().__init__(message)
        self.kind = kind


def refuse_live(entry):
    if entry.get('is_live') or entry.get('live_status') in ('is_live', 'is_upcoming', 'post_live'):
        raise Refused('live')


def with_photo(entry, site):
    """Instagram describes its photos like videos that have nothing but a preview."""
    if site == 'instagram' and not entry.get('formats') and not entry.get('url'):
        still = photo(entry)
        if still:
            entry['formats'] = [still]
            # yt-dlp calls everything a video, and the title becomes the name of the file.
            entry['title'] = re.sub(r'^Video by ', 'Photo by ', entry.get('title') or '')
    return entry


def without_samples(entry, site):
    """Of a song for paying listeners SoundCloud gives everybody else 30 seconds. Nobody wants that saved as the song."""
    formats = entry.get('formats')
    if site == 'soundcloud' and formats:
        entry['formats'] = [f for f in formats if (f.get('preference') or 0) > -10]
        if not entry['formats']:
            raise Refused('private', 'Only a sample')
    return entry


def song_address(yt_dlp, ydl, url):
    """The app of SoundCloud shares short links, which yt-dlp does not know. They can also lead to a list or a person."""
    parts = urllib.parse.urlsplit(url)
    if parts.hostname == 'on.soundcloud.com':
        try:
            with ydl.urlopen(url) as page:
                parts = urllib.parse.urlsplit(page.url)
        except yt_dlp.networking.exceptions.HTTPError as error:
            # The page itself does not matter, only where it is.
            parts = urllib.parse.urlsplit(error.response.url)
            if parts.hostname == 'on.soundcloud.com':
                raise
    if parts.hostname not in ('soundcloud.com', 'www.soundcloud.com', 'm.soundcloud.com'):
        raise Refused('elsewhere')
    if re.fullmatch(r'/[\w-]+/(sets/)?[\w-]+/s-\w+/?', parts.path):
        raise Refused('private', 'A secret link')
    if not SONG.fullmatch(parts.path):
        raise Refused('several')
    return f'https://soundcloud.com{parts.path}'


def photos_of_x(status):
    """yt-dlp only reads videos out of a post of X. Its photos stand beside them, in the size that was uploaded."""
    for post in (status, status.get('quoted_status') or {}):
        media = (post.get('extended_entities') or {}).get('media') or []
        if media:
            return [f for f in map(photo_of_x, media) if f]
    return []


def photo_of_x(media):
    address = re.fullmatch(r'(https://pbs\.twimg\.com/[\w/-]+)\.(jpe?g|png|webp)', str(media.get('media_url_https')))
    if media.get('type') != 'photo' or not address:
        return None
    sides = media.get('original_info') or {}

    def named(name):
        return f'{address[1]}?format={address[2]}&name={name}'

    return {
        'id': address[1].rsplit('/', 1)[1],
        'thumbnail': named('small'),
        'formats': [{
            # Every other name is a smaller copy.
            'format_id': PHOTO, 'url': named('orig'), 'ext': address[2], 'protocol': 'https',
            'vcodec': 'none', 'acodec': 'none', 'width': sides.get('width'), 'height': sides.get('height'),
        }],
    }


def post_of_x(ydl, url):
    """The videos of a post and then its photos, not yet processed."""
    posts = []
    extractor = ydl.get_info_extractor('Twitter')
    # Not part of what yt-dlp documents. Without it there are no photos, and videos still work.
    read = getattr(extractor, '_extract_status', None)
    if read:
        def remember(number):
            known = next((post for asked, post in posts if asked == number), None)
            posts.append((number, known or read(number)))
            return posts[-1][1]
        extractor._extract_status = remember

    # With the number of a photo yt-dlp only says that it is no video.
    url = re.sub(r'/photo/\d+/?(?=[?#]|$)', '', url)
    whole = re.sub(r'/video/\d+/?(?=[?#]|$)', '', url)
    try:
        info = ydl.extract_info(url, download=False, process=False)
    except Exception as error:  # noqa: BLE001
        # X calls a GIF a video in its links, and yt-dlp does not. Without the number it finds the GIF.
        if whole == url or not any('is not a video' in str(e) for e in causes(error)):
            raise
        url = whole
        info = ydl.extract_info(url, download=False, process=False)
    for _ in range(3):
        photos = photos_of_x(posts[-1][1]) if posts else []
        # A post without a video leads to the first link in its text, which is not what was asked for.
        if photos or info.get('_type') not in ('url', 'url_transparent'):
            break
        info = ydl.extract_info(info['url'], download=False, process=False, ie_key=info.get('ie_key'))
    if not photos or url != whole:
        return info
    about = {key: info.get(key) for key in ('title', 'uploader', 'uploader_id')}
    videos = [e for e in flat(info) if e.get('formats')]
    return {**about, '_type': 'playlist', 'entries': [*videos, *({**about, **still} for still in photos)]}


def reason(logger, site):
    """Why a post has nothing to download, as far as the site has said it."""
    # These two always come last, and are the words of yt-dlp itself.
    said = [m for m in logger.warnings if not re.search(r'Requested format is not|No video formats found', m)]
    for message in reversed(said):
        for kind, pattern in REASONS:
            if pattern.search(message):
                return kind
    # A post can be nothing but text. A page of YouTube always has a video.
    return 'broken' if site == 'youtube' else 'empty'


def look(yt_dlp, order, logger, _turn=0, _trip=None):
    with yt_dlp.YoutubeDL({**options(order, logger), 'skip_download': True}) as ydl:
        if order['site'] == 'x':
            info = post_of_x(ydl, order['url'])
            entries = [ydl.process_ie_result(entry, download=False, extra_info=origin(order)) for entry in flat(info)]
        else:
            url = song_address(yt_dlp, ydl, order['url']) if order['site'] == 'soundcloud' else order['url']
            info = ydl.extract_info(url, download=False)
            entries = flat(info)
    items = []
    for place, entry in enumerate(entries):
        refuse_live(entry)
        with_photo(entry, order['site'])
        without_samples(entry, order['site'])
        formats = usable(entry.get('formats') or ([entry] if entry.get('url') else []))
        seconds = entry.get('duration')
        ways = pictures(formats)
        alone = best_sound(formats)
        still = choose(formats, PHOTO)
        versions = [
            {'lines': lines, 'size': size(ways[lines], seconds)}
            for lines in sorted(ways, reverse=True)
        ]
        if not versions and not alone and not still:
            if any(f.get('has_drm') for f in entry.get('formats') or []):
                raise Refused('protected')
            continue
        items.append({
            'place': place,
            'title': text(entry.get('title')),
            'thumbnail': text(small_picture(entry) or entry.get('thumbnail'), 8000),
            'seconds': number(seconds),
            'versions': versions,
            # How much of a video is its sound is not known before.
            'sound': {'size': size([alone], seconds) if alone else None, 'ext': alone.get('ext') if alone else None}
            if alone or with_sound(formats) else None,
            'photo': still[0]['ext'] if still else None,
        })
    if not items:
        raise Refused(reason(logger, order['site']))
    first = entries[0]
    say(
        'found',
        title=text(info.get('title')) or text(first.get('title')),
        author=text(first.get('uploader')) or text(first.get('channel')) or text(first.get('uploader_id')),
        licence=text(first.get('license')),
        items=items,
        more=(info.get('playlist_count') or 0) > MAX_ITEMS,
    )


class TooSlow(Exception):
    """The site sends so little that asking for new addresses is quicker."""


class Trip:
    """What one run of this script remembers from try to try."""

    def __init__(self):
        self.most = 0
        self.slow = 0
        # The way that has brought a part of the file.
        self.proven = None
        self.now = None

    def reached(self, done):
        if done - self.most >= ONE_PIECE:
            self.most = done
            self.proven = self.now


class Meter:
    """Adds up the parts, and speaks four times a second."""

    def __init__(self, trip):
        self.trip = trip
        self.since = None
        self.parts = []
        self.done = {}
        self.sizes = {}
        self.spoken = 0

    def expect(self, parts, seconds):
        self.parts = [f['format_id'] for f in parts]
        self.sizes = {f['format_id']: size([f], seconds) for f in parts}

    def hook(self, state):
        part = state.get('info_dict', {}).get('format_id')
        self.done[part] = state.get('downloaded_bytes') or state.get('total_bytes') or self.done.get(part, 0)
        total = number(state.get('total_bytes')) or number(state.get('total_bytes_estimate'))
        if total:
            self.sizes[part] = total
        now = time.monotonic()
        done = sum(self.done.values())
        self.trip.reached(done)
        self.watch_speed(now, done, state.get('status') == 'finished')
        if now - self.spoken < 0.25 and state.get('status') != 'finished':
            return
        self.spoken = now
        sizes = [self.sizes.get(p) for p in self.parts]
        whole = sum(sizes) if sizes and all(sizes) else None
        say('progress', done=done, total=max(whole, done) if whole else None)


    def watch_speed(self, now, done, is_end):
        """YouTube in particular lets some addresses crawl for ever."""
        if self.since is None or is_end:
            self.since = now, done
        elif now - self.since[0] >= SLOW_SECONDS:
            is_slow = done - self.since[1] < SLOW_BYTES * (now - self.since[0])
            self.since = now, done
            if is_slow and self.trip.slow < SLOW_TRIES:
                self.trip.slow += 1
                raise TooSlow


def origin(order):
    """What yt-dlp wants to know about a part that it is given on its own."""
    return {'extractor': order['site'], 'extractor_key': order['site'], 'webpage_url': order['url'],
            'original_url': order['url']}


def resolved(ydl, info, depth=3):
    """Follows an answer that only names another address, such as the one behind a short link."""
    while depth and info.get('_type') in ('url', 'url_transparent'):
        info = ydl.extract_info(info['url'], download=False, process=False, ie_key=info.get('ie_key'))
        depth -= 1
    return info


def fetch(yt_dlp, order, logger, turn=0, trip=None):
    meter = Meter(trip or Trip())
    chosen = []

    def selector(context):
        parts = choose(context.get('formats'), order['wanted'])
        chosen.clear()
        for f in (from_server(part, context.get('formats'), turn) for part in parts):
            if f['format_id'] == PHOTO:
                kind = PHOTO
            elif order['wanted'] == SOUND or not has(f, 'vcodec'):
                kind = SOUND
            else:
                kind = COMPLETE if len(parts) == 1 else PICTURE
            # Another format must never continue the file of this one, so its name is in the name of the file.
            name = f"{kind}-{re.sub(r'[^0-9A-Za-z]+', '_', str(f['format_id']))[:40]}"
            file = os.path.join(order['folder'], f'{name}.{f.get("ext") or "mp4"}')
            chosen.append({'kind': kind, 'file': file, 'plain': is_plain(f) and not (kind == SOUND and has(f, 'vcodec'))})
            yield {**f, 'ta7weel_name': name}

    params = {
        **options(order, logger),
        'format': selector,
        'paths': {'home': order['folder']},
        'outtmpl': {'default': '%(ta7weel_name)s.%(ext)s'},
        'progress_hooks': [meter.hook],
    }
    with yt_dlp.YoutubeDL(params) as ydl:
        if order['site'] == 'x':
            info = post_of_x(ydl, order['url'])
        else:
            url = song_address(yt_dlp, ydl, order['url']) if order['site'] == 'soundcloud' else order['url']
            info = resolved(ydl, ydl.extract_info(url, download=False, process=False))
        entries = flat(info)
        if order['place'] >= len(entries):
            raise Refused('gone')
        entry = without_samples(with_photo(resolved(ydl, entries[order['place']]), order['site']), order['site'])
        refuse_live(entry)
        if not entry.get('formats') and not entry.get('url'):
            # yt-dlp would only say that there is nothing, and not why.
            raise Refused(reason(logger, order['site']))
        meter.expect(choose(entry.get('formats'), order['wanted']), entry.get('duration'))
        ydl.process_ie_result(entry, download=True, extra_info=origin(order))
    if not chosen:
        raise Refused(reason(logger, order['site']))
    if not all(os.path.isfile(part['file']) for part in chosen):
        raise Refused('broken', 'A part is missing')
    say('done', files=chosen)


# What went wrong


def causes(error):
    seen = []
    while error is not None and error not in seen:
        seen.append(error)
        inner = getattr(error, 'exc_info', None)
        error = getattr(error, 'cause', None) or (inner[1] if inner else None) or error.__cause__ or error.__context__
    return seen


def explain(error):
    """One of the kinds that Ta7weel knows. 'broken' means that yt-dlp no longer understands the site."""
    if isinstance(error, Refused):
        return error.kind
    chain = causes(error)
    if any(isinstance(e, OSError) and e.errno == 28 for e in chain):
        return 'full'
    # With the names of what they are a kind of, because there are many kinds of a lost connection.
    names = {kind.__name__ for e in chain for kind in type(e).__mro__}
    messages = ' | '.join(str(e) for e in chain)
    if 'TooSlow' in names:
        return 'connection'
    if 'GeoRestrictedError' in names:
        return 'country'
    if 'UserNotLive' in names:
        return 'live'
    if 'UnsupportedError' in names or 'No suitable extractor' in messages:
        return 'elsewhere'
    # The door of Ta7weel says this about an address that it does not let through.
    if 'Tunnel connection failed: 403' in messages:
        return 'refused'
    for kind, pattern in REASONS:
        if pattern.search(messages):
            return kind
    # A site that no longer lets yt-dlp in. The next version often knows how.
    if 'HTTP Error 403' in messages:
        return 'broken'
    if names & {'TransportError', 'IncompleteRead', 'ProxyError', 'SSLError', 'HTTPError', 'TimeoutError',
                'ConnectionError', 'ContentTooShortError'}:
        return 'connection'
    # A download only passes on the words of the last fault.
    if re.search(r'Giving up after|connection|timed out|EOF occurred|IncompleteRead', messages, re.IGNORECASE):
        return 'connection'
    return 'broken'


def ways(order):
    """In which order a site is asked. A site can turn away one of the two addresses of a phone and answer the other.
    With IPv4 many homes share one address, so YouTube often suspects it, and IPv6 comes first there.

    YouTube also answers some of its own apps without a riddle in JavaScript. A phone can need a minute for that
    riddle, so it is only solved when there is no other way.

    The last is the player for other web pages. It often answers an address that YouTube suspects, but has fewer
    versions, and none of a video that may not be shown elsewhere."""
    is_youtube = order['site'] == 'youtube'
    roads = [order.get('proxy'), *([order['proxy6']] if order.get('proxy6') else [])]
    if is_youtube:
        roads.reverse()
    manners = [{}]
    if is_youtube and order.get('quickjs'):
        manners = [{'quickjs': None}, {}, {'client': 'web_embedded'}]
    return [{**order, 'proxy': road, **manner} for manner in manners for road in roads]


def run(task, yt_dlp, order, logger, turn, trip):
    # A way that has just worked is only disturbed. Another one could be turned away, and hide that.
    left = [trip.proven] if trip.proven else ways(order)
    answer = None
    while left:
        way = left.pop(0)
        logger.warnings.clear()
        trip.now = way
        had = trip.most
        try:
            return knock(task, yt_dlp, way, logger, turn, trip)
        except Exception as error:  # noqa: BLE001
            kind = explain(error)
            if kind == 'connection' and trip.most > had:
                raise
            # What the site says is worth more than that another way did not work.
            if answer is None or kind not in ('connection', 'broken') and not way.get('client'):
                answer = error
            if kind == 'connection':
                left = [other for other in left if other['proxy'] != way['proxy']]
            elif kind in FINAL:
                break
            elif kind != 'busy':
                # The site has answered, so another address would hear the same.
                left = [other for other in left if other['proxy'] == way['proxy'] and not other.get('client')]
    raise answer


def knock(task, yt_dlp, order, logger, turn, trip):
    """YouTube now and then refuses a file that it has just offered. With new addresses it often comes."""
    for again in range(KNOCKS):
        try:
            say('alive')
            return task(yt_dlp, order, logger, turn, trip)
        except Exception as error:  # noqa: BLE001
            if again + 1 == KNOCKS or not any('HTTP Error 403' in str(e) for e in causes(error)):
                raise
            logger.warnings.clear()
            time.sleep(again + 1)


def engine(order):
    """The version of QuickJS, as yt-dlp sees it. Null when it cannot start."""
    try:
        from yt_dlp.utils._jsruntime import QuickJsRuntime
        return QuickJsRuntime(order['quickjs']).info.version
    except (ImportError, AttributeError, KeyError):
        return None


def persist(task, yt_dlp, order, logger):
    """Connections break, on phones all the time. A try that got further than the ones before gives new tries."""
    trip = Trip()
    turn = in_vain = 0
    while True:
        had = trip.most
        try:
            return run(task, yt_dlp, order, logger, turn, trip)
        except Exception as error:  # noqa: BLE001
            if explain(error) != 'connection':
                raise
            in_vain = 0 if trip.most > had else in_vain + 1
            if in_vain == TRIES:
                raise
            if in_vain > 1:
                # The phone can be in another network by now, where this way does not exist.
                trip.proven = None
        # TikTok in particular closes the connection now and then, and its other server answers.
        turn += 1
        time.sleep(2 * in_vain or 1)


def main():
    order = json.loads(sys.stdin.buffer.readline())
    end_with_the_app()
    sys.path.insert(0, order['ytdlp'])
    # Nothing but events may reach the output.
    sys.stdout = sys.stderr
    logger = Quiet()
    try:
        import yt_dlp
        from yt_dlp.version import __version__
        # All of these are needed for the first link. Loaded once, Python keeps them in a faster form.
        from yt_dlp.extractor import instagram, soundcloud, tiktok, twitter, youtube  # noqa: F401
        task = {'look': look, 'fetch': fetch}.get(order['task'])
        if task:
            persist(task, yt_dlp, order, logger)
        else:
            say('ready', version=__version__, engine=engine(order))
    except BaseException as error:  # noqa: BLE001
        say('problem', kind=explain(error), text=str(error)[:2000])
        if order.get('debug'):
            print('\n'.join(logger.lines), file=sys.stderr)
    # Threads of yt-dlp must not hold up the end.
    sys.__stdout__.flush()
    os._exit(0)


if __name__ == '__main__':
    main()
