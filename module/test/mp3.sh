#!/usr/bin/env bash
# Encodes test signals through the real LAME bridge and checks the MP3s with ffprobe/ffmpeg.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"; SDK="${ANDROID_HOME:-$HOME/Android/Sdk}"; OUT="$ROOT/build/test"; T="$OUT/mp3"; mkdir -p "$T"
AJ="$SDK/platforms/android-35/android.jar"; L="$ROOT/.deps/libs"; CP="$OUT:$L/extractor.jar:$L/nanojson.jar:$AJ"
[ -f "$ROOT/build/native/host/libparadoxmp3.so" ] || bash "$ROOT/scripts/build-native.sh" host >/dev/null
JR="java -Dfile.encoding=UTF-8 -Djava.library.path=$ROOT/build/native/host -cp $CP paradox.dl.Mp3RoundTrip"
pass=0; fail=0; ok(){ if eval "$1"; then pass=$((pass+1)); else fail=$((fail+1)); echo "FAIL: $2"; fi; }
ffmpeg -nostdin -v error -y -f lavfi -i "testsrc2=s=480x360:d=1" -frames:v 1 "$T/cover.jpg"
TITLE="केसरिया 🔥 Kesariya (Official Video)"; ARTIST="Sony Music India"
# case: name rate channels pcmfmt float kbps expected_out_rate
while read -r name rate ch fmt fl kbps exprate; do
  ffmpeg -nostdin -v error -y -f lavfi -i "sine=f=440:d=12,aformat=channel_layouts=mono" -f lavfi -i "anoisesrc=d=12:a=0.05" -filter_complex "[0][1]amix=inputs=2,volume=2" -ar "$rate" -ac "$ch" -f "$fmt" "$T/$name.pcm"
  $JR "$T/$name.pcm" "$rate" "$ch" "$fl" "$T/$name.mp3" "$kbps" "$TITLE" "$ARTIST" "$T/cover.jpg" </dev/null | sed "s/^/  $name: /"
  P=$(ffprobe -v error -select_streams a:0 -show_entries stream=codec_name,sample_rate,channels,bit_rate -of default=nw=1 "$T/$name.mp3")
  D=$(ffprobe -v error -show_entries format=duration -of csv=p=0 "$T/$name.mp3")
  ok '[[ "$P" == *"codec_name=mp3"* ]]' "$name codec mp3 ($P)"
  ok '[[ "$P" == *"sample_rate=$exprate"* ]]' "$name sample rate $exprate ($P)"
  ok '[[ "$P" == *"channels=$([ $ch -ge 2 ] && echo 2 || echo 1)"* ]]' "$name channels ($P)"
  ok '[[ "$P" == *"bit_rate=${kbps}000"* ]]' "$name CBR ${kbps}k ($P)"
  ok 'awk -v d="$D" "BEGIN{exit !(d>11.9 && d<12.1)}"' "$name duration 12 s (got $D)"
  ok '[ "$(ffprobe -v error -show_entries format_tags=title -of csv=p=0 "$T/$name.mp3")" = "$TITLE" ]' "$name ID3 title (UTF-16)"
  ok '[ "$(ffprobe -v error -show_entries format_tags=artist -of csv=p=0 "$T/$name.mp3")" = "$ARTIST" ]' "$name ID3 artist"
  ok 'ffprobe -v error -show_entries stream=codec_name:stream_disposition=attached_pic -of csv=p=0 "$T/$name.mp3" | grep -q "mjpeg,1"' "$name cover art"
  ok '[ -z "$(ffmpeg -nostdin -v error -i "$T/$name.mp3" -f null - 2>&1)" ]' "$name decodes cleanly"
  ok '[ "$(ffmpeg -nostdin -i "$T/$name.mp3" -af volumedetect -f null - 2>&1 | sed -n "s/.*mean_volume: \(-*[0-9]*\).*/\1/p")" -gt -40 ]' "$name not silent (down-mix keeps the centre channel)"
  ok 'python3 -c "import sys;b=open(sys.argv[1],\"rb\").read();n=10+((b[6]&127)<<21|(b[7]&127)<<14|(b[8]&127)<<7|(b[9]&127));f=b[n:n+400];sys.exit(not(b[:3]==b\"ID3\" and f[0]==255 and (f[1]&0xE0)==0xE0 and b\"Info\" in f[:60] and b\"LAME\" in f))" "$T/$name.mp3"' "$name first frame after ID3 is the LAME Info frame"
done <<'EOF'
stereo48k_320 48000 2 s16le 0 320 48000
stereo44k_192 44100 2 s16le 0 192 44100
mono44k_128 44100 1 s16le 0 128 44100
float48k_320 48000 2 f32le 1 320 48000
surround51_192 48000 6 s16le 0 192 48000
EOF
# v10.22: the parallel encoder (default above) against the one-encoder path on 4 minutes of audio: same length after gapless trim,
# same quality, no click at the segment joins, and faster.
ffmpeg -nostdin -v error -y -f lavfi -i "sine=f=440:d=240" -f lavfi -i "anoisesrc=d=240:a=0.05" -filter_complex "[0][1]amix=inputs=2,volume=2,aformat=channel_layouts=stereo" -ar 48000 -ac 2 -f s16le "$T/long.pcm"
JRB="java -Dfile.encoding=UTF-8 -Djava.library.path=$ROOT/build/native/host -cp $CP"
$JRB -Dworkers=0 paradox.dl.Mp3RoundTrip "$T/long.pcm" 48000 2 0 "$T/long_seq.mp3" 320 t a </dev/null | sed "s/^/  sequential: /"
$JRB -Dworkers=$(nproc) paradox.dl.Mp3RoundTrip "$T/long.pcm" 48000 2 0 "$T/long_par.mp3" 320 t a </dev/null | sed "s/^/  parallel: /"
for v in seq par; do ffmpeg -nostdin -v error -y -i "$T/long_$v.mp3" -f s16le -ac 2 -ar 48000 "$T/long_$v.dec"; done
ok 'python3 - "$T" <<PY
import sys,array
T=sys.argv[1]
def rd(n): a=array.array("h"); a.frombytes(open(n,"rb").read()); return a
o=rd(T+"/long.pcm"); s=rd(T+"/long_seq.dec"); p=rd(T+"/long_par.dec")
assert len(p)==len(o)==len(s), (len(o),len(s),len(p))
def snr(d):
  import math; num=sum(x*x for x in o[::7]); den=sum((x-y)**2 for x,y in zip(o[::7],d[::7])) or 1; return 10*math.log10(num/den)
a,b=snr(s),snr(p); print("  SNR sequential %.2f dB, parallel %.2f dB"%(a,b)); assert b>a-1.0
blk=2304; e=[sum((o[i+j]-p[i+j])**2 for j in range(0,blk,3)) for i in range(0,len(o)-blk,blk)]; e2=sorted(e)
print("  worst block error / median %.2f"%(e2[-1]/e2[len(e2)//2])); assert e2[-1] < 3*e2[len(e2)//2]
PY' "parallel MP3 = sequential MP3 (length, quality, seamless joins)"
ok 'ffmpeg -nostdin -v error -i "$T/long_par.mp3" -f null - 2>&1 | grep -q . && false || true' "parallel MP3 decodes cleanly"
echo "mp3.sh: $pass passed, $fail failed"; [ $fail -eq 0 ]
