"""Makes the video and audio samples in testing/src/main/assets/samples.

They are drawn and calculated here, so nobody else has rights in them. The tests use the committed files. Run this
again only to add a sample, and look at what it makes. It needs ffmpeg 6 with libx264, libx265, libvpx, libopus,
libvorbis, libmp3lame and zscale, which are not part of the build:

    python3 testing/samples/make_media_samples.py

Every video shows four colours, and across the middle a white bar that grows from the left edge to the right one.
So one frame is enough to tell what time it is, and which way up it is. Every sound has 440 Hz in its first second,
880 Hz in the second and 1320 Hz in the third.
"""

import math
import pathlib
import struct
import subprocess
import tempfile

ROOT = pathlib.Path(__file__).resolve().parents[2]
OUT = ROOT / "testing/src/main/assets/samples"
SECONDS, RATE = 3, 30

# The corners from the top left: right and then down.
COLORS = [(200, 60, 50), (60, 170, 80), (50, 80, 190), (230, 230, 220)]


def frame(width: int, height: int, time: float) -> bytes:
    def row(left, right):
        return bytes(left) * (width // 2) + bytes(right) * (width - width // 2)

    top, bottom = row(*COLORS[:2]), row(*COLORS[2:])
    white = round(width * time / SECONDS)
    bar = b"\xff\xff\xff" * white + b"\0\0\0" * (width - white)
    bar_top, bar_height = height * 7 // 16, height // 8
    return top * bar_top + bar * bar_height + bottom * (height - bar_top - bar_height)


def video(folder: pathlib.Path, width: int, height: int) -> list[str]:
    path = folder / f"{width}x{height}.rgb"
    if not path.exists():
        with path.open("wb") as file:
            for number in range(SECONDS * RATE):
                file.write(frame(width, height, number / RATE))
    return ["-f", "rawvideo", "-pix_fmt", "rgb24", "-s", f"{width}x{height}", "-r", str(RATE), "-i", str(path)]


def sound(folder: pathlib.Path, rate: int = 48_000, channels: int = 2) -> list[str]:
    path = folder / f"{rate}-{channels}.pcm"
    if not path.exists():
        with path.open("wb") as file:
            phase = 0.0
            for number in range(SECONDS * rate):
                phase += 2 * math.pi * 440 * (number // rate + 1) / rate
                file.write(struct.pack("<h", round(9000 * math.sin(phase))) * channels)
    return ["-f", "s16le", "-ar", str(rate), "-ac", str(channels), "-i", str(path)]


def ffmpeg(*arguments: str) -> None:
    subprocess.run(["ffmpeg", "-v", "error", "-y", *arguments], check=True)


def older_formats(folder: pathlib.Path, plain: list[str]) -> None:
    """What only the FFmpeg of the app reads, and sounds with a title and a cover."""
    small, stereo = video(folder, 320, 240), sound(folder, 44_100)
    group = ["-g", str(RATE)]
    ffmpeg(*small, *stereo, "-c:v", "mpeg4", "-tag:v", "XVID", "-q:v", "4", *group, "-c:a", "libmp3lame",
           "-b:a", "96k", *plain, str(OUT / "old.avi"))
    ffmpeg(*small, *stereo, "-c:v", "flv1", "-q:v", "4", *group, "-c:a", "libmp3lame", "-b:a", "96k", *plain,
           str(OUT / "old.flv"))
    ffmpeg(*small, *stereo, "-c:v", "wmv2", "-q:v", "4", *group, "-c:a", "wmav2", "-b:a", "96k", *plain,
           str(OUT / "old.wmv"))
    # Stored with 240 x 240 pixels that are wider than high, and in two halves, like the video of a DVD.
    ffmpeg(*small, *stereo, "-vf", "scale=240:240,setsar=4/3,tinterlace=interleave_top,fps=30", "-c:v", "mpeg2video",
           "-flags:v", "+ildct+ilme+bitexact", "-q:v", "4", "-g", "15", "-c:a", "mp2", "-b:a", "128k", *plain[:2],
           "-map_metadata", "-1", str(OUT / "old.mpg"))
    ffmpeg("-i", str(OUT / "clip.mkv"), "-c", "copy", *plain, "-muxdelay", "0", str(OUT / "camera.ts"))

    tags = ["-metadata", "title=\u0631\u0633\u0627\u0644\u0629 \"one\"", "-metadata", "artist=Ta7weel's sample"]
    cover = folder / "cover.png"
    ffmpeg(*small, "-frames:v", "1", "-vf", "scale=64:64", *plain, str(cover))
    with_cover = [*stereo, "-i", str(cover), "-map", "0:a", "-map", "1:v", "-c:v", "mjpeg", "-disposition:v",
                  "attached_pic", *plain, *tags, "-metadata", "album=Samples", "-metadata", "track=3/9"]
    ffmpeg(*with_cover, "-c:a", "aac", "-b:a", "96k", "-f", "ipod", str(OUT / "song.m4a"))
    ffmpeg(*stereo, "-c:a", "wmav2", "-b:a", "96k", *plain, *tags, str(OUT / "sound.wma"))
    # One voice with the settings of WhatsApp.
    ffmpeg(*sound(folder, 16_000, 1), "-c:a", "libopus", "-b:a", "24k", "-application", "voip", *plain, *tags,
           str(OUT / "voice-note.opus"))


def main() -> None:
    # A frame that can be shown without the ones before it, every second.
    keyframes = ["-g", str(RATE), "-keyint_min", str(RATE), "-sc_threshold", "0"]
    to_709 = "scale=out_color_matrix=bt709:out_range=tv,format=yuv420p"
    tags_709 = ["-color_primaries", "bt709", "-color_trc", "bt709", "-colorspace", "bt709", "-color_range", "tv"]
    h264 = ["-vf", to_709, "-c:v", "libx264", "-crf", "23", "-bf", "2", *keyframes, *tags_709]
    aac = ["-c:a", "aac", "-b:a", "96k"]
    # Without the names and versions of the programs, so that the files only change when the pictures do.
    plain = ["-fflags", "+bitexact", "-flags:v", "+bitexact", "-flags:a", "+bitexact", "-map_metadata", "-1"]

    with tempfile.TemporaryDirectory() as name:
        folder = pathlib.Path(name)
        small, wide, high = video(folder, 320, 240), video(folder, 1920, 1080), video(folder, 240, 320)
        stereo = sound(folder)

        ffmpeg(*small, *stereo, *h264, *aac, *plain, str(OUT / "clip.mkv"))
        ffmpeg(*wide, *stereo, *h264, *aac, *plain, str(OUT / "clip-1080p.mp4"))
        # Long enough to end the app in the middle of a conversion.
        ffmpeg(
            "-stream_loop", "9", "-i", str(OUT / "clip-1080p.mp4"), "-c", "copy", *plain, str(OUT / "clip-long.mp4"),
        )
        ffmpeg(*small, *h264, *plain, "-movflags", "+faststart", str(OUT / "silent.mp4"))

        # A phone held upright stores the picture on its side, and how to turn it.
        side = folder / "side.mp4"
        ffmpeg(*high, *stereo, *h264[:1], f"transpose=cclock,{to_709}", *h264[2:], *aac, *plain, str(side))
        ffmpeg(
            "-display_rotation", "-90", "-i", str(side), "-c", "copy", *plain,
            "-metadata", "location=+15.5000+065.2500/", "-metadata", "creation_time=2026-07-15T18:30:45Z",
            "-metadata", "title=Sample owner", str(OUT / "clip-turned.mov"),
        )

        # Thirty frames in the first second, and ten in each of the others.
        ffmpeg(
            *small, *stereo, *h264[:1], f"select='lt(n,30)+not(mod(n,3))',{to_709}", *h264[2:], "-fps_mode", "vfr",
            *aac, *plain, str(OUT / "clip-uneven.mp4"),
        )

        for curve, transfer in (("hlg", "arib-std-b67"), ("pq", "smpte2084")):
            change = (
                "zscale=min=gbr:pin=bt709:tin=bt709:rin=full:m=gbr:p=bt709:t=linear:npl=203,format=gbrpf32le,"
                f"zscale=m=bt2020nc:p=bt2020:t={transfer}:r=limited:npl=203,format=yuv420p10le"
            )
            tags = f"colorprim=bt2020:transfer={transfer}:colormatrix=bt2020nc:range=limited:repeat-headers=1"
            if curve == "pq":
                tags += ":max-cll=1000,203:master-display=G(13250,34500)B(7500,3000)R(34000,16000)WP(15635,16450)L(10000000,50)"
            ffmpeg(
                *small, *stereo, "-vf", change, "-c:v", "libx265", "-crf", "24", "-tag:v", "hvc1",
                "-x265-params", f"log-level=error:keyint={RATE}:min-keyint={RATE}:scenecut=0:{tags}",
                "-color_primaries", "bt2020", "-color_trc", transfer, "-colorspace", "bt2020nc", "-color_range", "tv",
                *aac, *plain, str(OUT / f"clip-hdr-{curve}.mp4"),
            )
            # Emulators cannot decode HEVC with 10 bits. AV1 they can.
            ffmpeg(
                *small, *stereo, "-vf", change, "-c:v", "libaom-av1", "-crf", "30", "-b:v", "0", "-cpu-used", "4",
                "-g", str(RATE), "-color_primaries", "bt2020", "-color_trc", transfer, "-colorspace", "bt2020nc",
                "-color_range", "tv", *aac, *plain, str(OUT / f"clip-hdr-{curve}-av1.mp4"),
            )
            # The graphics of newer emulators show 10 bits as plain grey, so these have the same colours in 8.
            ffmpeg(
                *small, *stereo, "-vf", f"{change},format=yuv420p", *h264[2:], *aac, *plain,
                "-color_primaries", "bt2020", "-color_trc", transfer, "-colorspace", "bt2020nc", "-color_range", "tv",
                str(OUT / f"clip-hdr-{curve}-8bit.mp4"),
            )

        ffmpeg(
            *small, *stereo, "-vf", to_709, "-c:v", "libx265", "-crf", "24", "-tag:v", "hvc1",
            "-x265-params", f"log-level=error:keyint={RATE}:min-keyint={RATE}:scenecut=0", *tags_709,
            *aac, *plain, str(OUT / "clip-hevc.mov"),
        )
        ffmpeg(
            *small, *stereo, "-vf", to_709, "-c:v", "libvpx-vp9", "-crf", "32", "-b:v", "0", "-g", str(RATE),
            *tags_709, "-c:a", "libopus", "-b:a", "64k", *plain, str(OUT / "clip.webm"),
        )
        ffmpeg(
            *small, *sound(folder, 16_000, 1), "-vf", "format=yuv420p", "-c:v", "mpeg4", "-q:v", "6", "-g", str(RATE),
            *aac, *plain, str(OUT / "clip.3gp"),
        )

        ffmpeg(*stereo, *aac, *plain, "-f", "ipod", str(OUT / "sound.m4a"))
        ffmpeg(*stereo, *aac, *plain, str(OUT / "sound.aac"))
        ffmpeg(*stereo, "-c:a", "libmp3lame", "-b:a", "96k", *plain, str(OUT / "sound.mp3"))
        ffmpeg(*stereo, "-c:a", "libopus", "-b:a", "64k", *plain, str(OUT / "sound.opus"))
        ffmpeg(*stereo, "-c:a", "libvorbis", "-q:a", "3", *plain, str(OUT / "sound.ogg"))
        ffmpeg(*sound(folder, 8_000, 1), "-c:a", "pcm_s16le", *plain, str(OUT / "sound.wav"))
        ffmpeg(*sound(folder, 96_000, 1), "-c:a", "flac", *plain, str(OUT / "sound.flac"))
        ffmpeg(*sound(folder, 44_100, 6), "-c:a", "flac", *plain, str(OUT / "surround.flac"))
        older_formats(folder, plain)

    # Nothing here can write AMR. These frames say that there is nothing to hear, for three seconds.
    (OUT / "sound.amr").write_bytes(b"#!AMR\n" + b"\x7c" * (SECONDS * 50))
    # A pause as phones write it: every eighth frame describes the noise, the others are empty.
    pause = b"\x44" + bytes(5) + b"\x7c" * 7
    (OUT / "pause.amr").write_bytes(b"#!AMR\n" + pause * (SECONDS * 50 // 8) + b"\x7c" * (SECONDS * 50 % 8))

    whole = (OUT / "silent.mp4").read_bytes()
    (OUT / "cut-off.mp4").write_bytes(whole[: len(whole) // 2])


if __name__ == "__main__":
    main()
