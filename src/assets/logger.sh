#!/system/bin/sh
# logger.sh - READ-ONLY log kept on the console. Every second it notes AYN's performance mode and
# the minimum, maximum and current frequency of each core group.
# It shows what each mode changes without depending on the USB cable. It stops by itself.
# Usage: sh logger.sh [seconds]   Output: /data/local/tmp/thorguard_logger.txt
export PATH=/system/bin:/system/xbin:/vendor/bin:$PATH
umask 022
OUT=/data/local/tmp/thorguard_logger.txt
PIDF=/data/local/tmp/thorguard_logger.pid
SECS=${1:-600}
case "$SECS" in ''|*[!0-9]*) SECS=600 ;; esac
[ "$SECS" -gt 1800 ] && SECS=1800

if [ -f "$PIDF" ]; then
  OLD=$(cat "$PIDF" 2>/dev/null)
  if [ -n "$OLD" ] && grep -q "logger.sh" "/proc/$OLD/cmdline" 2>/dev/null; then
    exit 0
  fi
fi
echo $$ > "$PIDF"
chmod 644 "$PIDF"
echo "# start $(date '+%Y-%m-%d %H:%M:%S'), every 1 s for $SECS s. pN = minimum/maximum/current/governor" > "$OUT"
chmod 644 "$OUT"

C=/sys/devices/system/cpu/cpufreq
K=/sys/class/kgsl/kgsl-3d0
M=/sys/kernel/msm_performance/parameters
END=$(( $(date +%s) + SECS ))
while [ "$(date +%s)" -lt "$END" ]; do
  L="mode=$(settings get system performance_mode)"
  for p in 0 3 7; do
    L="$L p$p=$(cat $C/policy$p/scaling_min_freq)/$(cat $C/policy$p/scaling_max_freq)/$(cat $C/policy$p/scaling_cur_freq)/$(cat $C/policy$p/scaling_governor)"
  done
  L="$L msm_min=[$(cat $M/cpu_min_freq)] msm_max=[$(cat $M/cpu_max_freq)] sched_boost=$(cat /proc/sys/walt/sched_boost)"
  L="$L gpu=$(cat $K/min_pwrlevel)/$(cat $K/max_pwrlevel)/$(cat $K/gpuclk) fan=$(settings get system fan_mode)"
  echo "$(date +%H:%M:%S) $L" >> "$OUT"
  sleep 1
done
echo "# end $(date +%H:%M:%S)" >> "$OUT"
rm -f "$PIDF"
