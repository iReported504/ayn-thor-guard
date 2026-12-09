#!/system/bin/sh
# diag.sh - READ-ONLY diagnosis. It dumps to /data/local/tmp/thorguard_diag.txt everything that
# governs CPU and GPU frequency and temperature, so it can be read from the PC with adb.
# It writes to no system setting.
export PATH=/system/bin:/system/xbin:/vendor/bin:$PATH
umask 022
OUT=/data/local/tmp/thorguard_diag.txt
TAG=${1:-untagged}

show() {
  # show PATH [PREFIX]: prints "name=value" of a small file, on one line.
  [ -f "$1" ] || return
  _v=$(head -c 400 "$1" 2>&1 | tr '\n' ' ')
  echo "$2$(basename "$1")=$_v"
}

{
  echo "### tag=$TAG date=$(date '+%Y-%m-%d %H:%M:%S') id=$(id -u)"

  echo "### cpufreq"
  for p in /sys/devices/system/cpu/cpufreq/policy*; do
    echo "## $(basename "$p")"
    for f in "$p"/*; do show "$f" "  "; done
    for d in "$p"/*/; do
      [ -d "$d" ] || continue
      for f in "$d"*; do show "$f" "  $(basename "$d")/"; done
    done
  done

  echo "### cores"
  for c in /sys/devices/system/cpu/cpu[0-9]*; do
    echo "## $(basename "$c") online=$(cat "$c/online" 2>/dev/null)"
    if [ -d "$c/core_ctl" ]; then
      for f in "$c"/core_ctl/*; do show "$f" "  core_ctl/"; done
    fi
  done

  echo "### walt"
  for f in /proc/sys/walt/*; do show "$f" "  "; done
  for d in /proc/sys/walt/*/; do
    [ -d "$d" ] || continue
    for f in "$d"*; do show "$f" "  $(basename "$d")/"; done
  done

  echo "### msm_performance"
  for f in /sys/kernel/msm_performance/parameters/*; do show "$f" "  "; done

  echo "### gpu"
  K=/sys/class/kgsl/kgsl-3d0
  for f in "$K"/*; do show "$f" "  "; done
  for f in "$K"/devfreq/*; do show "$f" "  devfreq/"; done

  echo "### buses"
  for d in /sys/devices/system/cpu/bus_dcvs/*/; do
    [ -d "$d" ] || continue
    for f in "$d"*; do show "$f" "  $(basename "$d")/"; done
  done

  echo "### groups"
  for g in top-app foreground background system-background restricted; do
    echo "  $g cpus=$(cat /dev/cpuset/$g/cpus 2>&1) uclamp.min=$(cat /dev/cpuctl/$g/cpu.uclamp.min 2>&1) uclamp.max=$(cat /dev/cpuctl/$g/cpu.uclamp.max 2>&1) latency_sensitive=$(cat /dev/cpuctl/$g/cpu.uclamp.latency_sensitive 2>&1)"
  done

  echo "### temperatures"
  for z in /sys/class/thermal/thermal_zone*; do
    echo "  $(basename "$z") $(cat "$z/type" 2>/dev/null) temp=$(cat "$z/temp" 2>&1)"
  done

  echo "### cooling"
  for c in /sys/class/thermal/cooling_device*; do
    echo "  $(basename "$c") $(cat "$c/type" 2>/dev/null) cur=$(cat "$c/cur_state" 2>&1) max=$(cat "$c/max_state" 2>&1)"
  done

  echo "### processes"
  ps -A -o PID,PPID,USER,%CPU,ARGS | grep -iE "clustertune|perf-hal|perfservice|thermal|guard.sh|pservice" | grep -v grep | cut -c1-220

  echo "### properties"
  getprop | grep -iE "perf|fan|thermal|cpufreq|sched" | head -60

  echo "### AYN settings"
  for k in performance_mode fan_mode fan_speed fan_thermal_management_area is_quick_set_performance_and_fan_enable; do
    echo "  $k=$(settings get system $k)"
  done
  echo "### permissions of the caps and the minimums"
  ls -l /sys/devices/system/cpu/cpufreq/policy*/scaling_max_freq /sys/devices/system/cpu/cpufreq/policy*/scaling_min_freq 2>&1
  echo "### Thor Guard underclock"
  for f in status.txt uc.state uc.level uc.modes supported.txt whitelist.saved guard.state sentinel.pid; do
    echo "## $f: $(tr '\n' ';' < "$(dirname "$0")/$f" 2>&1)"
  done
  echo "## memory marker: $(ls "$(dirname "$0")/memory.on" 2>&1)"
  echo "## uc.log (tail)"
  tail -n 15 "$(dirname "$0")/uc.log" 2>&1
  echo "### app folder"
  ls -la "$(dirname "$0")" 2>&1
  echo "### end"
} > "$OUT.tmp" 2>&1
mv -f "$OUT.tmp" "$OUT"
chmod 644 "$OUT"
