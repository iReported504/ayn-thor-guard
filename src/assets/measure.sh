#!/system/bin/sh
# measure.sh SECONDS "LEVEL:LEVEL:..." [SETTLE] - measures the underclock level by level with a game open.
# It switches levels with the same scripts and checks as the app, waits for things to settle and notes
# a sample every 2 seconds: frequencies, CPU and GPU load, power and temperatures. When each level
# ends it notes the frames Android counted. At the end it restores the level that was set.
# It only runs if the underclock is already on. A manual level is written "manual,C0,C3,C7".
# With "stop" as the first argument it cuts a measurement in progress; the app then restores the level.
# It does not measure unless a game is drawing: it checks the frames before starting each level.
# Output: /data/local/tmp/thorguard_measure.txt
DIR=$(cd "$(dirname "$0")" 2>/dev/null && pwd)
[ -n "$DIR" ] || exit 1
. "$DIR/common.sh"

OUT=/data/local/tmp/thorguard_measure.txt
PIDF=$DIR/measure.pid
if [ "$1" = "stop" ]; then
  OLD=$(cat "$PIDF" 2>/dev/null)
  if [ -n "$OLD" ] && grep -q "measure.sh" "/proc/$OLD/cmdline" 2>/dev/null; then
    kill "$OLD" 2>/dev/null
    echo "# measurement stopped by hand $(date +%H:%M:%S)" >> "$OUT"
  fi
  rm -f "$PIDF"
  dumpsys SurfaceFlinger --timestats -disable > /dev/null 2>&1
  exit 0
fi
SECS=${1:-90}
LIST=$2
SETTLE=${3:-20}
case "$SECS" in "" | *[!0-9]*) SECS=90 ;; esac
case "$SETTLE" in "" | *[!0-9]*) SETTLE=20 ;; esac
[ "$SECS" -gt 300 ] && SECS=300
[ "$SECS" -lt 10 ] && SECS=10

if [ -f "$PIDF" ]; then
  OLD=$(cat "$PIDF" 2>/dev/null)
  if [ -n "$OLD" ] && grep -q "measure.sh" "/proc/$OLD/cmdline" 2>/dev/null; then
    exit 0
  fi
fi
echo $$ > "$PIDF"

echo "# underclock measurement, start $(date '+%Y-%m-%d %H:%M:%S'), $SECS s per level after $SETTLE s of settling" > "$OUT"
chmod 644 "$OUT"

uc_look
case "$UC_SUMMARY" in
  "active "*) ;;
  *)
    echo "# not measuring: the underclock is not on ($UC_SUMMARY)" >> "$OUT"
    rm -f "$PIDF"
    exit 1
    ;;
esac
ORIGINAL=$(cat "$DIR/uc.level" 2>/dev/null)

# Files read on each sample, in this order. The temperature zones are looked up by name.
Z_CPU=""
Z_GPU=""
Z_XO=""
Z_BAT=""
Z_PMIC=""
for z in /sys/class/thermal/thermal_zone*; do
  case "$(cat "$z/type" 2>/dev/null)" in
    cpu-*) Z_CPU="$Z_CPU $z/temp" ;;
    gpuss-*) Z_GPU="$Z_GPU $z/temp" ;;
    xo-therm) Z_XO="$z/temp" ;;
    battery) Z_BAT="$z/temp" ;;
    pm8550_tz) Z_PMIC="$z/temp" ;;
  esac
done
set -- $Z_CPU
N_CPU=$#
set -- $Z_GPU
N_GPU=$#
K=/sys/class/kgsl/kgsl-3d0
P=/sys/class/power_supply
FIXED="$UC_CPUFREQ/policy0/scaling_cur_freq $UC_CPUFREQ/policy3/scaling_cur_freq $UC_CPUFREQ/policy7/scaling_cur_freq $K/gpubusy $K/gpuclk $P/usb/current_now $P/usb/voltage_now $P/battery/current_now $P/battery/voltage_now"
echo "# columns: n f0 f3 f7 gpu_busy gpu_total gpu_hz usb_uA usb_uV bat_uA bat_uV | $N_CPU CPU zones | $N_GPU GPU zones | xo battery pmic | per core busy:total" >> "$OUT"
echo "# AYN mode=$(settings get system performance_mode) fan=$(settings get system fan_mode) on screen=$(dumpsys activity activities 2>/dev/null | awk '/topResumedActivity=/ { s = $0; sub(/.* u[0-9]+ /, "", s); sub(/\/.*/, "", s); printf "%s ", s }')" >> "$OUT"

measure_level() {
  echo "$1" | tr ',' ' ' > "$DIR/uc.level"
  sh "$DIR/underclock_on.sh"
  uc_look
  uc_read_level
  # If the script rejected the level, the previous caps are still set: that does not count as applied.
  if [ "${UC_SUMMARY%% *}" != "active" ] || [ "$UC_NOW" != "$UC_WANT" ]; then
    echo "## level=$1 COULD NOT BE APPLIED ($UC_SUMMARY; $(cat "$DIR/uc.error" 2>/dev/null))" >> "$OUT"
    return 1
  fi
  echo "## level=$1 caps=$(echo $UC_NOW | tr ' ' '/') applied=$(date +%H:%M:%S)" >> "$OUT"
  dumpsys SurfaceFlinger --timestats -enable -clear > /dev/null 2>&1
  sleep "$SETTLE"
  # Without a game drawing there is nothing to measure: it stops and the level is restored.
  _frames=$(dumpsys SurfaceFlinger --timestats -dump 2>/dev/null | awk '/^layerName = /{ j = ($0 ~ /SurfaceView/) } j && /^totalFrames = /{ if ($3 + 0 > m) m = $3 + 0 } END { print m + 0 }')
  if [ "$_frames" -lt 100 ]; then
    echo "## level=$1 NO GAME ON SCREEN ($_frames frames in $SETTLE s): measuring stops" >> "$OUT"
    NO_GAME=1
    return 1
  fi
  dumpsys SurfaceFlinger --timestats -clear > /dev/null 2>&1
  echo "## measured from $(date +%H:%M:%S)" >> "$OUT"
  _n=0
  _end=$((SECS / 2))
  while [ $_n -lt $_end ]; do
    echo "$_n $(cat $FIXED $Z_CPU $Z_GPU $Z_XO $Z_BAT $Z_PMIC 2>/dev/null | tr '\n' ' ')| $(awk '/^cpu[0-9]/ { b = $2 + $3 + $4 + $7 + $8 + $9; printf "%d:%d ", b, b + $5 + $6 }' /proc/stat)" >> "$OUT"
    sleep 2
    _n=$((_n + 1))
  done
  echo "## frames until $(date +%H:%M:%S)" >> "$OUT"
  dumpsys SurfaceFlinger --timestats -dump 2>/dev/null | awk '
    /^(statsStart|statsEnd|totalFrames|missedFrames|displayOnTime)/ && !layer { print "#g " $0 }
    /^layerName = / { layer = 1; game = ($0 ~ /SurfaceView/) }
    layer && game { print "#f " $0 }
  ' | cut -c1-900 >> "$OUT"
}

NO_GAME=0
for level in $(echo "$LIST" | tr ':' ' '); do
  measure_level "$level"
  [ "$NO_GAME" = 1 ] && break
done

# Leave it as it was.
dumpsys SurfaceFlinger --timestats -disable > /dev/null 2>&1
if [ -n "$ORIGINAL" ]; then
  echo "$ORIGINAL" > "$DIR/uc.level"
  sh "$DIR/underclock_on.sh"
fi
uc_look
echo "# end $(date +%H:%M:%S), level restored: $UC_SUMMARY caps=$(echo $UC_NOW | tr ' ' '/')" >> "$OUT"
rm -f "$PIDF"
