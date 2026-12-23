#!/usr/bin/env bash
# Makes the small streams of the tests, again if they ever have to change. Needs ffmpeg.
# A test picture and a tone, six seconds in parts of two.
set -euo pipefail
cd "$(dirname "$0")/resources"
rm -rf streams && mkdir -p streams/{ts,hls,dash} && cd streams

quiet=(-hide_banner -loglevel error -y)
picture=(-f lavfi -i testsrc2=size=160x90:rate=10:duration=6)
small=(-f lavfi -i testsrc2=size=64x36:rate=10:duration=6)
tone=(-f lavfi -i sine=frequency=440:sample_rate=22050:duration=6)
h264=(-c:v libx264 -profile:v baseline -pix_fmt yuv420p -g 20 -sc_threshold 0 -crf 38 -bf 0)
aac=(-c:a aac -b:a 24k -ac 1)
exact=(-fflags +bitexact -flags:v +bitexact -flags:a +bitexact -map_metadata -1)
hls=(-f hls -hls_time 2 -hls_playlist_type vod)

# One list, with picture and sound in the same MPEG-TS parts.
ffmpeg "${quiet[@]}" "${picture[@]}" "${tone[@]}" "${h264[@]}" "${aac[@]}" "${exact[@]}" "${hls[@]}" \
  -hls_segment_filename ts/part%d.ts ts/index.m3u8

# Two qualities, and the sound on its own.
parts=("${hls[@]}" -hls_segment_type fmp4)
ffmpeg "${quiet[@]}" "${picture[@]}" "${h264[@]}" "${exact[@]}" "${parts[@]}" \
  -hls_fmp4_init_filename big-start.mp4 -hls_segment_filename hls/big%d.m4s hls/big.m3u8
ffmpeg "${quiet[@]}" "${small[@]}" "${h264[@]}" "${exact[@]}" "${parts[@]}" \
  -hls_fmp4_init_filename small-start.mp4 -hls_segment_filename hls/small%d.m4s hls/small.m3u8
ffmpeg "${quiet[@]}" "${tone[@]}" "${aac[@]}" "${exact[@]}" "${parts[@]}" \
  -hls_fmp4_init_filename sound-start.mp4 -hls_segment_filename hls/sound%d.m4s hls/sound.m3u8
cat > hls/index.m3u8 <<'LIST'
#EXTM3U
#EXT-X-VERSION:7
#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="sound",NAME="Tone",DEFAULT=YES,URI="sound.m3u8"
#EXT-X-STREAM-INF:BANDWIDTH=60000,RESOLUTION=64x36,CODECS="avc1.42c00a,mp4a.40.2",AUDIO="sound"
small.m3u8
#EXT-X-STREAM-INF:BANDWIDTH=120000,RESOLUTION=160x90,CODECS="avc1.42c00a,mp4a.40.2",AUDIO="sound"
big.m3u8
LIST

ffmpeg "${quiet[@]}" "${picture[@]}" "${tone[@]}" "${h264[@]}" "${aac[@]}" "${exact[@]}" \
  -f dash -seg_duration 2 -use_template 1 -use_timeline 1 \
  -init_seg_name 'start$RepresentationID$.m4s' -media_seg_name 'part$RepresentationID$-$Number$.m4s' \
  -adaptation_sets "id=0,streams=v id=1,streams=a" dash/index.mpd
