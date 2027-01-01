"""Tests of fetch.py. They need Python and nothing else, and never use the network.

    python3 source/social/src/test/python/test_fetch.py
"""

import errno
import importlib.util
import json
import os
import ssl
import subprocess
import sys
import tempfile
import unittest
import unittest.mock
from pathlib import Path

SCRIPT = Path(__file__).parents[2] / 'main/assets/downloader/fetch.py'
spec = importlib.util.spec_from_file_location('fetch', SCRIPT)
fetch = importlib.util.module_from_spec(spec)
sys.dont_write_bytecode = True
spec.loader.exec_module(fetch)


def file(name, **facts):
    return {'format_id': name, 'url': f'https://example.org/{name}', 'protocol': 'https', 'ext': 'mp4', **facts}


def video(name, height, codec='avc1.64', **facts):
    return file(name, height=height, width=height * 16 // 9, vcodec=codec, acodec='none', **facts)


def sound(name, codec='mp4a.40.2', **facts):
    return file(name, vcodec='none', acodec=codec, ext='m4a', **facts)


def names(parts):
    return [f['format_id'] for f in parts]


class Choosing(unittest.TestCase):
    youtube = [
        file('board', protocol='mhtml', ext='mhtml', vcodec='none', acodec='none'),
        file('18', height=360, width=640, vcodec='avc1', acodec='mp4a', tbr=400),
        video('134', 360, tbr=300), video('137', 1080, tbr=4000), video('248', 1080, 'vp9', tbr=5000),
        video('401', 2160, 'av01.0', tbr=9000), video('313', 2160, 'vp9', tbr=9500),
        sound('140', abr=129, language_preference=10), sound('251', 'opus', abr=160, language_preference=10),
        sound('140-dub', abr=129, language_preference=-1),
    ]

    def test_a_number_of_lines_is_the_most(self):
        self.assertEqual(['137', '140'], names(fetch.choose(self.youtube, '1080')))
        self.assertEqual(['137', '140'], names(fetch.choose(self.youtube, '1439')))
        self.assertEqual(['313', '140'], names(fetch.choose(self.youtube, '2160')))

    def test_the_smallest_is_taken_when_all_are_larger(self):
        self.assertEqual(360, fetch.lines_of(fetch.choose(self.youtube, '144')[0]))

    def test_the_sound_is_the_original_in_a_format_that_plays_everywhere(self):
        self.assertEqual(['140'], names(fetch.choose(self.youtube, 'sound')))

    def test_a_list_without_a_word_about_the_sound_loses_against_a_file(self):
        listed = file('233', protocol='m3u8_native', vcodec='none', quality=-1)
        formats = [listed, sound('139', abr=48, quality=2, language_preference=-1),
                   sound('140', abr=129, quality=3, language_preference=-1)]
        self.assertEqual(['140'], names(fetch.choose(formats, 'sound')))

    def test_an_upright_video_is_named_by_its_short_side(self):
        self.assertEqual(1080, fetch.lines_of({'width': 1080, 'height': 1920}))
        self.assertEqual(0, fetch.lines_of({}))

    def test_a_picture_without_sound_loses_against_a_complete_file(self):
        formats = [video('silent', 1920), file('whole', height=720, width=1280)]
        self.assertEqual(['whole'], names(fetch.choose(formats, '1080')))

    def test_the_pieces_of_instagram_are_silent_even_when_it_does_not_say_so(self):
        whole = {'format_id': '1', 'url': 'https://a/1', 'protocol': 'https', 'ext': 'mp4'}
        piece = {'format_id': 'dash-1v', 'url': 'https://a/2', 'protocol': 'https', 'ext': 'mp4',
                 'container': 'mp4_dash', 'format_note': 'DASH video', 'width': 720, 'height': 1280}
        self.assertEqual(['1'], [f['format_id'] for f in fetch.choose([whole, piece], '1080')])
        sound = {'format_id': 'dash-1a', 'url': 'https://a/3', 'protocol': 'https', 'ext': 'm4a',
                 'container': 'm4a_dash', 'format_note': 'DASH audio'}
        self.assertEqual(['dash-1v', 'dash-1a'], [f['format_id'] for f in fetch.choose([whole, piece, sound], '1080')])
        self.assertEqual(['dash-1a'], [f['format_id'] for f in fetch.choose([whole, piece, sound], 'sound')])

    def test_the_next_try_asks_the_other_server(self):
        first = {'format_id': 'h264_540p_9-0', 'url': 'https://v16.example/a', 'height': 960, 'width': 540}
        second = {**first, 'format_id': 'h264_540p_9-1', 'url': 'https://v19.example/a'}
        other = {**first, 'format_id': 'h265_540p_7-1', 'url': 'https://v20.example/b'}
        formats = [{**f, 'protocol': 'https', 'ext': 'mp4'} for f in (first, second, other)]
        asked = [fetch.from_server(formats[1], formats, turn)['format_id'] for turn in range(3)]
        self.assertEqual(['h264_540p_9-1', 'h264_540p_9-0', 'h264_540p_9-1'], asked)
        self.assertEqual('h265_540p_7-1', fetch.from_server(formats[2], formats, 1)['format_id'])

    def test_the_song_of_tiktok_is_not_the_sound_of_the_video(self):
        song = {**sound('audio', 'mp3'), 'ext': 'mp3'}
        large = video('h265_1080p_9-0', 1080, 'h265')
        small = file('h264_540p_5-0', height=576, width=1024, vcodec='h264', acodec='aac', tbr=500)
        middle = file('h264_720p_7-0', height=720, width=1280, vcodec='h264', acodec='aac', tbr=700)
        self.assertEqual(['h264_720p_7-0'], names(fetch.choose([large, middle, small, song], '1080')))
        self.assertEqual(['h264_540p_5-0'], names(fetch.choose([large, middle, small, song], 'sound')))
        # A post of photos has nothing else.
        self.assertEqual(['audio'], names(fetch.choose([song], 'sound')))

    def test_a_video_that_may_be_silent_offers_no_sound(self):
        self.assertEqual([], fetch.choose([file('http-1', height=720, width=1280)], 'sound'))

    def test_a_silent_video_is_still_a_video(self):
        self.assertEqual(['silent'], names(fetch.choose([video('silent', 720)], '720')))

    def test_the_file_without_a_mark_is_better(self):
        formats = [file('marked', height=720, width=1280, tbr=900, format_note='watermarked'),
                   file('clean', height=720, width=1280, tbr=500)]
        self.assertEqual(['clean'], names(fetch.choose(formats, '720')))

    def test_a_protected_file_is_never_chosen(self):
        formats = [video('locked', 1080, has_drm=True), file('open', height=360, width=640)]
        self.assertEqual(['open'], names(fetch.choose(formats, '1080')))
        self.assertEqual([], fetch.choose([video('locked', 1080, has_drm=True)], '1080'))

    def test_only_a_photo_is_a_photo(self):
        entry = fetch.with_photo({'title': 'Video by somebody', 'thumbnails': [
            {'url': 'https://e.org/s.jpg?x=1', 'width': 10, 'height': 10},
            {'url': 'https://e.org/l.webp?x=1', 'width': 99, 'height': 99}]}, 'instagram')
        self.assertEqual('webp', fetch.choose(entry['formats'], 'photo')[0]['ext'])
        self.assertEqual('Photo by somebody', entry['title'])
        self.assertEqual([], fetch.choose(self.youtube, 'photo'))
        unknown = fetch.photo({'thumbnails': [{'url': 'https://e.org/small.jpg'}, {'url': 'https://e.org/best.jpg'}]})
        self.assertEqual('https://e.org/best.jpg', unknown['url'])
        self.assertNotIn('formats', fetch.with_photo({'thumbnails': [{'url': 'a'}]}, 'youtube'))

    def test_the_photos_of_x_come_in_the_size_that_was_uploaded(self):
        def media(name, kind='photo'):
            return {'type': kind, 'media_url_https': f'https://pbs.twimg.com/{name}',
                    'original_info': {'width': 4000, 'height': 3000}}

        first, second = fetch.photos_of_x({'extended_entities': {'media': [
            media('media/A-b_c.jpg'), media('ext_tw_video_thumb/1/pu/img/v.jpg', 'video'), media('media/D.png')]}})
        self.assertEqual('https://pbs.twimg.com/media/A-b_c?format=jpg&name=orig', first['formats'][0]['url'])
        self.assertEqual(['photo'], names(fetch.choose(first['formats'], 'photo')))
        self.assertEqual('png', second['formats'][0]['ext'])
        quoted = {'quoted_status': {'extended_entities': {'media': [media('media/Q.jpg')]}}}
        self.assertEqual(['Q'], [p['id'] for p in fetch.photos_of_x(quoted)])
        self.assertEqual([], fetch.photos_of_x({}))
        self.assertEqual([], fetch.photos_of_x({'extended_entities': {'media': [
            {'type': 'photo', 'media_url_https': 'https://example.org/media/A.jpg'}]}}))

    def test_a_size_is_only_given_when_all_of_it_is_known(self):
        self.assertEqual(30, fetch.size([file('a', filesize=10), file('b', filesize_approx=20)], None))
        self.assertIsNone(fetch.size([file('a', filesize=10), video('b', 10)], 5))
        self.assertEqual(125_000, fetch.size([video('b', 10, tbr=100)], 10))
        self.assertEqual(16_000, fetch.size([sound('s')], 1))
        # X names a rate that its files never reach.
        self.assertIsNone(fetch.size([video('b', 10, tbr=100, filesize_approx=125_000,
                                            url='https://video.twimg.com/b.mp4')], 10))

    def test_only_one_ordinary_file_is_plain(self):
        self.assertTrue(fetch.is_plain(file('a')))
        self.assertFalse(fetch.is_plain(file('a', container='m4a_dash')))
        self.assertFalse(fetch.is_plain(file('a', protocol='m3u8_native')))
        self.assertFalse(fetch.is_plain(file('a', protocol='http_dash_segments')))


class Explaining(unittest.TestCase):
    """The sentences are those of yt-dlp."""

    def check(self, kind, *messages):
        for message in messages:
            self.assertEqual(kind, fetch.explain(Exception(message)), message)

    def test_what_a_site_says(self):
        self.check('busy', "[youtube] a: Sign in to confirm you're not a bot. Use --cookies",
                   'Unable to download JSON metadata: HTTP Error 429: Too Many Requests',
                   'Your IP address is blocked from accessing this post')
        self.check('protected', 'This video is DRM protected')
        self.check('live', 'This live event will begin in 3 hours.', 'Premieres in 2 days')
        self.check('empty', 'No video could be found in this tweet', 'There is no video in this post')
        self.check('country', 'The uploader has not made this video available in your country')
        self.check('private', 'Private video. Sign in if you have been granted access',
                   'NSFW tweet requires authentication. Use --cookies',
                   "Join this channel to get access to members-only content",
                   'This account is private. Log in to follow this account')
        self.check('gone', 'Video unavailable. This video has been removed by the uploader',
                   'Unable to download webpage: HTTP Error 404: Not Found')
        self.check('refused', 'Tunnel connection failed: 403 Forbidden')
        self.check('elsewhere', "No suitable extractor (Generic) found for URL https://example.org")
        self.check('broken', 'Unable to extract universal data for rehydration', "'NoneType' object has no attribute")

    def test_what_the_phone_says(self):
        full = OSError(errno.ENOSPC, 'No space left on device')
        outer = Exception('unable to write data')
        outer.__cause__ = full
        self.assertEqual('full', fetch.explain(outer))
        self.assertEqual('connection', fetch.explain(TimeoutError('timed out')))
        self.assertEqual('connection', fetch.explain(ConnectionResetError('reset by peer')))
        untrusted = ssl.SSLCertVerificationError(1, 'certificate verify failed: unable to get local issuer certificate')
        self.assertEqual('connection', fetch.explain(untrusted))
        # What a download says about it, with no cause.
        self.check('connection', '[download] Got error: [WinError 10054] An existing connection was forcibly closed by '
                   'the remote host. Giving up after 3 retries',
                   '[SSL: UNEXPECTED_EOF_WHILE_READING] EOF occurred in violation of protocol (_ssl.c:1082)')

    def test_a_site_that_shuts_yt_dlp_out_needs_a_newer_one(self):
        self.check('broken', 'unable to download video data: HTTP Error 403: Forbidden')

    def test_a_circle_of_causes_has_an_end(self):
        first, second = Exception('a'), Exception('b')
        first.__cause__, second.__cause__ = second, first
        self.assertEqual('broken', fetch.explain(first))


class BadConnections(unittest.TestCase):
    """What becomes of a download when the connection breaks, with a site that says what the test wants."""

    YOUTUBE = {'site': 'youtube', 'task': 'fetch', 'proxy': 'old', 'proxy6': 'new', 'quickjs': '/js'}

    def setUp(self):
        for name, stand_in in {'say': lambda *_, **__: None, 'time.sleep': lambda _: None}.items():
            patch = unittest.mock.patch.object(fetch.time if '.' in name else fetch, name.split('.')[-1], stand_in)
            patch.start()
            self.addCleanup(patch.stop)
        self.asked = []

    def load(self, *tries):
        """Each of [tries] is how many bytes there are at its end, and the fault that ended it."""
        left = list(tries)

        def task(_yt_dlp, order, _logger, turn, trip):
            self.asked.append(order['proxy'])
            done, fault = left.pop(0)
            meter = fetch.Meter(trip)
            meter.expect([], 0)
            meter.hook({'info_dict': {'format_id': 'v'}, 'downloaded_bytes': done})
            if fault:
                raise fault
            return 'whole'

        return fetch.persist(task, None, self.YOUTUBE, fetch.Quiet())

    def test_a_broken_connection_never_leads_to_the_address_that_is_turned_away(self):
        cut = ConnectionResetError('reset by peer')
        tries = [(number * 1_000_000, cut) for number in range(1, 30)]
        self.assertEqual('whole', self.load(*tries, (30_000_000, None)))
        self.assertEqual({'new'}, set(self.asked))

    def test_without_getting_further_it_ends_and_says_what_is_wrong(self):
        cut = ConnectionResetError('reset by peer')
        bot = Exception('Sign in to confirm you’re not a bot')
        with self.assertRaises(ConnectionResetError):
            self.load((1_000_000, cut), *[(1_000_000, cut)] * 20)
        self.assertLess(len(self.asked), 9)
        # In another network the way that worked may be gone.
        self.assertEqual({'old', 'new'}, set(self.asked))
        with self.assertRaisesRegex(Exception, 'bot'):
            self.load(*[(0, bot)] * 9)

    def test_a_site_that_crawls_is_asked_for_new_addresses_twice(self):
        clock = iter(range(0, 100_000, 5))
        with unittest.mock.patch.object(fetch.time, 'monotonic', lambda: next(clock)):
            trip = fetch.Trip()
            slow = 0
            for _ in range(5):
                meter = fetch.Meter(trip)
                try:
                    for step in range(20):
                        meter.hook({'info_dict': {'format_id': 'v'}, 'downloaded_bytes': step * 5_000})
                except fetch.TooSlow as error:
                    self.assertEqual('connection', fetch.explain(error))
                    slow += 1
            self.assertEqual(fetch.SLOW_TRIES, slow)
            meter = fetch.Meter(fetch.Trip())
            for step in range(100):
                meter.hook({'info_dict': {'format_id': 'v'}, 'downloaded_bytes': step * 5 * 60_000})


FAKE = '''
import os
from types import SimpleNamespace
from . import networking
from .networking import exceptions
class Twitter:
    def _extract_status(self, number):
        return {"extended_entities": {"media": [{"type": "photo", "original_info": {"width": 40, "height": 30},
            "media_url_https": f"https://pbs.twimg.com/media/{n}.jpg"} for n in number]}}
class YoutubeDL:
    def __init__(self, params):
        self.params = params
        self.twitter = Twitter()
    def get_info_extractor(self, key): return self.twitter
    def __enter__(self): return self
    def __exit__(self, *rest): pass
    def urlopen(self, url):
        # Where a short link of SoundCloud ends.
        class Page(SimpleNamespace):
            def __enter__(self): return self
            def __exit__(self, *rest): pass
        if "wall" in url: raise exceptions.HTTPError(Page(url="https://soundcloud.com/ann/a-song?si=1"))
        if "closed" in url: raise exceptions.HTTPError(Page(url=url))
        ends = {"list": "https://soundcloud.com/ann/sets/album", "person": "https://soundcloud.com/ann/likes",
                "secret": "https://soundcloud.com/ann/a-song/s-Ab1", "away": "https://example.org/ann/a-song"}
        return Page(url=ends.get(url.rsplit("/")[-1], "https://m.soundcloud.com/ann/a-song?si=1&utm_source=x"))
    def extract_info(self, url, download, process=True, ie_key=None):
        print("this must not reach the output")
        if url.startswith("https://soundcloud.com/ann/"):
            sample = {"format_id": "http_mp3_preview", "url": "https://e.org/1", "protocol": "http", "ext": "mp3",
                      "vcodec": "none", "preference": -10}
            whole = [{"format_id": "hls_aac", "url": "https://e.org/2", "protocol": "m3u8_native", "ext": "m4a", "abr": 160,
                      "vcodec": "none", "acodec": "mp4a.40.2", "container": "m4a_dash"},
                     {"format_id": "hls_mp3", "url": "https://e.org/3", "protocol": "m3u8_native", "ext": "mp3",
                      "vcodec": "none", "acodec": None, "abr": 128}]
            return {"title": "A song", "uploader": "Ann", "duration": 8, "thumbnail": "https://e.org/original.png",
                    "thumbnails": [{"id": "t300x300", "url": "https://e.org/300.jpg"}],
                    "formats": [sample] if "paid" in url else [sample, whole[0]] if "aac" in url else [sample, *whole]}
        if "gone" in url: raise Exception("Video unavailable")
        if "/photo/" in url or "gif" in url and "/video/" in url: raise Exception("Media #1 is not a video")
        if "still" in url:
            self.twitter._extract_status("AB")
            return {"_type": "url", "url": "https://example.org/another-page", "title": "t"}
        if "refused" in url:
            mark = os.path.join(self.params["paths"]["home"], "refused")
            with open(mark, "a") as f: f.write("x")
            if os.path.getsize(mark) < 3: raise Exception("unable to download video data: HTTP Error 403: Forbidden")
        if "/one" in url or "/other" in url:
            road = self.params["proxy"]
            with open(os.path.join(self.params["cachedir"], "roads"), "a") as f: f.write(road + " ")
            if road == "new" and "/away" in url: raise Exception("Tunnel connection failed: 502 Bad Gateway: timed out")
            if ("old" if "/one" in url else "new") == road:
                self.params["logger"].warning("Sign in to confirm you\u2019re not a bot. Use --cookies")
                return {"title": "t", "formats": []}
        if "suspected" in url:
            if self.params["extractor_args"]:
                if "/nowhere" in url: raise Exception("Video unavailable. Playback on other websites is disabled")
                return {"title": "t", "formats": [{"format_id": "w", "url": "https://e.org/w", "protocol": "https",
                    "ext": "mp4", "height": 360, "width": 640, "vcodec": "h264", "acodec": "aac"}]}
            self.params["logger"].warning("Sign in to confirm you\u2019re not a bot. Use --cookies")
            return {"title": "t", "formats": []}
        if "bot" in url:
            self.params["logger"].warning("Sign in to confirm you\u2019re not a bot. Use --cookies")
            self.params["logger"].warning("No video formats found!")
            self.params["logger"].warning("Requested format is not available")
            return {"title": "t", "formats": []}
        if "silence" in url:
            self.params["logger"].warning("Requested format is not available")
            return {"title": "t", "formats": []}
        if "riddle" in url and not self.params["js_runtimes"]:
            self.params["logger"].warning("This video is unavailable")
            return {"title": "t", "formats": []}
        if "short" in url: return {"_type": "url", "url": "https://x.com/a", "ie_key": "Twitter"}
        if "empty" in url:
            self.params["logger"].warning("This account is private")
            return {"title": "t", "formats": []}
        if "whole" in url or "gif" in url:
            return {"title": "t", "duration": 10, "formats": [
                {"format_id": "h264", "url": "https://e.org/w", "protocol": "https", "ext": "mp4", "height": 720,
                 "width": 1280, "vcodec": "h264", "acodec": "aac", "filesize": 4}]}
        return {"title": "\\u062a\\u062d\\u0648\\u064a\\u0644", "uploader": "u", "duration": 10, "formats": [
            {"format_id": "p", "url": "https://e.org/p", "protocol": "https", "ext": "mp4", "height": 720, "width": 1280,
             "vcodec": "avc1", "acodec": "none", "filesize": 4, "container": "mp4_dash"},
            {"format_id": "s", "url": "https://e.org/s", "protocol": "https", "ext": "m4a", "vcodec": "none",
             "acodec": "mp4a", "filesize": 2}]}
    def process_ie_result(self, entry, download, extra_info):
        if not download: return entry
        for part in self.params["format"](entry):
            name = self.params["outtmpl"]["default"] % {**part}
            with open(os.path.join(self.params["paths"]["home"], name), "w") as f: f.write("data")
            for hook in self.params["progress_hooks"]:
                hook({"info_dict": part, "status": "finished", "downloaded_bytes": part.get("filesize", 4),
                      "total_bytes": part.get("filesize", 4)})
'''

FAKE_ERROR = '''
class HTTPError(Exception):
    def __init__(self, response):
        super().__init__("HTTP Error 403: Forbidden")
        self.response = response
'''


class Running(unittest.TestCase):
    """The whole script with something small in place of yt-dlp."""

    def setUp(self):
        self.folder = tempfile.TemporaryDirectory()
        self.addCleanup(self.folder.cleanup)
        self.root = Path(self.folder.name)
        program = self.root / 'program/yt_dlp'
        (program / 'extractor').mkdir(parents=True)
        (program / '__init__.py').write_text(FAKE)
        (program / 'networking').mkdir()
        (program / 'networking/__init__.py').write_text('')
        (program / 'networking/exceptions.py').write_text(FAKE_ERROR)
        (program / 'version.py').write_text("__version__ = '2099.01.01'")
        for name in ('__init__', 'instagram', 'soundcloud', 'tiktok', 'twitter', 'youtube'):
            (program / f'extractor/{name}.py').write_text('')

    def start(self):
        return subprocess.Popen([sys.executable, '-B', SCRIPT], stdin=subprocess.PIPE, stdout=subprocess.PIPE,
                                stderr=subprocess.DEVNULL, text=True)

    def ask(self, **order):
        order = {'site': 'youtube', 'ytdlp': str(self.root / 'program'), 'cache': str(self.root),
                 'folder': str(self.root), 'place': 0, **order}
        with self.start() as process:
            process.stdin.write(json.dumps(order) + '\n')
            process.stdin.flush()
            events = [json.loads(line) for line in process.stdout]
        self.assertEqual(0, process.returncode)
        # These only say that it still works on it.
        return [event for event in events if event['event'] != 'alive']

    def test_it_says_its_version(self):
        self.assertEqual([{'event': 'ready', 'version': '2099.01.01', 'engine': None}], self.ask(task='check'))

    def test_it_looks(self):
        found, = self.ask(task='look', url='https://youtu.be/a')
        self.assertEqual('تحويل', found['title'])
        self.assertEqual([{'lines': 720, 'size': 6}], found['items'][0]['versions'])
        self.assertEqual({'size': 2, 'ext': 'm4a'}, found['items'][0]['sound'])

    def test_it_fetches_both_parts(self):
        *progress, done = self.ask(task='fetch', url='https://youtu.be/a', wanted='1080')
        self.assertEqual([['picture', False], ['sound', True]], [[f['kind'], f['plain']] for f in done['files']])
        self.assertTrue(all(os.path.isfile(f['file']) for f in done['files']))
        self.assertEqual({'event': 'progress', 'done': 6, 'total': 6}, progress[-1])

    def test_it_takes_the_sound_out_of_a_video(self):
        found = self.ask(task='look', url='https://t.co/whole', site='tiktok')[-1]
        self.assertEqual({'size': None, 'ext': None}, found['items'][0]['sound'])
        *_, done = self.ask(task='fetch', url='https://t.co/whole', wanted='sound', site='tiktok')
        self.assertEqual([['sound', False]], [[f['kind'], f['plain']] for f in done['files']])

    def test_a_song_is_an_mp3_where_there_is_one(self):
        for address in ('https://soundcloud.com/ann/a-song', 'https://on.soundcloud.com/abc',
                        'https://on.soundcloud.com/wall'):
            found = self.ask(task='look', url=address, site='soundcloud')[-1]
            item, = found['items']
            self.assertEqual({'size': 128_000, 'ext': 'mp3'}, item['sound'], address)
            self.assertEqual([], item['versions'])
            self.assertEqual('https://e.org/300.jpg', item['thumbnail'])
            *_, done = self.ask(task='fetch', url=address, wanted='sound', site='soundcloud')
            file, = done['files']
            self.assertEqual(['sound', True, '.mp3'], [file['kind'], file['plain'], file['file'][-4:]])

    def test_a_song_without_an_mp3_comes_as_it_is(self):
        song = {'url': 'https://soundcloud.com/ann/aac', 'site': 'soundcloud'}
        self.assertEqual('m4a', self.ask(task='look', **song)[-1]['items'][0]['sound']['ext'])
        file, = self.ask(task='fetch', wanted='sound', **song)[-1]['files']
        self.assertEqual(['sound', False], [file['kind'], file['plain']])

    def test_a_sample_is_never_taken_for_the_song(self):
        for order in ({'task': 'look'}, {'task': 'fetch', 'wanted': 'sound'}):
            answer = self.ask(url='https://soundcloud.com/ann/paid', site='soundcloud', **order)[-1]
            self.assertEqual('private', answer['kind'])

    def test_a_short_link_of_soundcloud_that_is_no_song(self):
        for name, kind in {'list': 'several', 'person': 'several', 'secret': 'private', 'away': 'elsewhere',
                           'closed': 'broken'}.items():
            answer = self.ask(task='look', url=f'https://on.soundcloud.com/{name}', site='soundcloud')[-1]
            self.assertEqual(kind, answer['kind'], name)

    def test_it_follows_a_short_link(self):
        *_, done = self.ask(task='fetch', url='https://t.co/short', wanted='sound', site='x')
        self.assertEqual(['sound'], [f['kind'] for f in done['files']])

    def test_it_saves_the_photos_of_x(self):
        for address in ('https://x.com/still/status/1', 'https://x.com/still/status/1/photo/2?s=46'):
            found, = self.ask(task='look', url=address, site='x')
            self.assertEqual([[0, 'jpg'], [1, 'jpg']], [[i['place'], i['photo']] for i in found['items']])
        *_, done = self.ask(task='fetch', url=address, wanted='photo', site='x', place=1)
        self.assertEqual([['photo', True]], [[f['kind'], f['plain']] for f in done['files']])

    def test_a_gif_of_x_is_found_with_a_link_that_calls_it_a_video(self):
        for address in ('https://x.com/gif/status/1', 'https://x.com/gif/status/1/video/1?s=46'):
            found = self.ask(task='look', url=address, site='x')[-1]
            self.assertEqual('found', found['event'], address)
            self.assertEqual([720], [v['lines'] for v in found['items'][0]['versions']])

    def test_the_riddle_of_youtube_is_only_solved_when_nothing_else_helps(self):
        found, = self.ask(task='look', url='https://youtu.be/riddle', quickjs='/qjs')
        self.assertEqual(720, found['items'][0]['versions'][0]['lines'])
        self.assertEqual('done', self.ask(task='fetch', url='https://youtu.be/riddle', quickjs='/qjs', wanted='720')[-1]['event'])
        self.assertEqual('gone', self.ask(task='look', url='https://youtu.be/riddle')[-1]['kind'])
        ways = fetch.ways({'site': 'youtube', 'quickjs': '/qjs'})
        self.assertEqual([(None, None), ('/qjs', None), ('/qjs', 'web_embedded')],
                         [(way['quickjs'], way.get('client')) for way in ways])
        self.assertEqual(1, len(fetch.ways({'site': 'x', 'quickjs': '/qjs'})))

    def test_a_site_that_turns_one_address_away_is_asked_from_the_other(self):
        for site, url, roads in (
            ('youtube', 'https://e.org/one', 'new '),
            ('youtube', 'https://e.org/other', 'new old '),
            ('youtube', 'https://e.org/other/away', 'new old '),
            ('tiktok', 'https://e.org/one', 'old new '),
            ('tiktok', 'https://e.org/other', 'old '),
        ):
            for order in ({'task': 'look'}, {'task': 'fetch', 'wanted': '720'}):
                with self.subTest(site=site, url=url, **order):
                    asked = self.root / 'roads'
                    asked.unlink(missing_ok=True)
                    answer = self.ask(url=url, site=site, proxy='old', proxy6='new', quickjs='/js', **order)[-1]
                    self.assertIn(answer['event'], ('found', 'done'))
                    self.assertEqual(roads, asked.read_text())

    def test_the_player_for_other_pages_is_asked_when_both_addresses_are_suspected(self):
        roads = {'proxy': 'old', 'proxy6': 'new', 'quickjs': '/js'}
        for order in ({'task': 'look'}, {'task': 'fetch', 'wanted': '720'}):
            self.assertIn(self.ask(url='https://e.org/suspected', **roads, **order)[-1]['event'], ('found', 'done'))
        # That it may not be shown elsewhere is not the reason.
        self.assertEqual('busy', self.ask(task='look', url='https://e.org/suspected/nowhere', **roads)[-1]['kind'])

    def test_the_reason_of_the_site_stays_when_the_other_address_does_not_work(self):
        answer = self.ask(task='look', url='https://e.org/one/away', proxy='old', proxy6='new')[-1]
        self.assertEqual('busy', answer['kind'])

    def test_a_refused_file_is_asked_for_again(self):
        *_, done = self.ask(task='fetch', url='https://youtu.be/refused', wanted='720')
        self.assertEqual('done', done['event'])
        self.assertEqual(3, (self.root / 'refused').stat().st_size)

    def test_the_words_of_yt_dlp_do_not_hide_those_of_the_site(self):
        self.assertEqual('busy', self.ask(task='look', url='https://youtu.be/bot')[-1]['kind'])
        self.assertEqual('broken', self.ask(task='look', url='https://youtu.be/silence')[-1]['kind'])
        self.assertEqual('empty', self.ask(task='look', url='https://x.com/silence', site='x')[-1]['kind'])

    def test_it_explains(self):
        self.assertEqual('gone', self.ask(task='look', url='https://youtu.be/gone')[-1]['kind'])
        self.assertEqual('private', self.ask(task='look', url='https://youtu.be/empty')[-1]['kind'])
        self.assertEqual('gone', self.ask(task='fetch', url='https://youtu.be/a', wanted='1', place=5)[-1]['kind'])

    def test_it_ends_with_the_app(self):
        (self.root / 'program/yt_dlp/version.py').write_text('import time; time.sleep(60)')
        with self.start() as process:
            process.stdin.write(json.dumps({'task': 'check', 'ytdlp': str(self.root / 'program')}) + '\n')
            process.stdin.close()
            self.assertEqual(3, process.wait(timeout=10))


if __name__ == '__main__':
    unittest.main()
