#!/system/bin/sh
# status.sh [watch] - writes to status.txt how everything is, for the app to read.
# With "watch" it also looks after what is on: it restores the underclock if the system removed its
# lock, lets go without a fight if another app changed the caps, and makes sure the sentinel runs.
DIR=$(cd "$(dirname "$0")" 2>/dev/null && pwd)
[ -n "$DIR" ] || exit 1
MODE=$1
. "$DIR/common.sh"

uc_look
if [ "$MODE" = "watch" ]; then
  if [ "$UC_SUMMARY" = "loose" ]; then
    uc_note "lock lost (caps now: $UC_NOW, locked: $UC_LOCKED of $UC_TOTAL): restoring it"
    # underclock_on.sh calls this script again, without "watch", and leaves status.txt up to date.
    sh "$DIR/underclock_on.sh"
    exit 0
  fi
  if [ "$UC_SUMMARY" = "foreign" ]; then
    uc_note "another app changed the caps (now: $UC_NOW): Thor Guard lets go of the underclock"
    rm -f "$UC_MODES"
    echo "busy" > "$UC_STATE"
    uc_look
  fi
fi

# The memory state is what lmkd really reads: the properties, not the device_config table.
E=$(lmkd_prop use_new_strategy)
C=$(lmkd_prop critical)
if [ "$MODE" = "watch" ]; then
  # The memory marker follows the truth: it exists only if the settings are applied.
  if memory_set; then
    [ -f "$DIR/memory.on" ] || : > "$DIR/memory.on"
  else
    rm -f "$DIR/memory.on"
  fi
  anything_on && sentinel_start
fi

supported_compute
{
  echo "time=$(date '+%H:%M:%S')"
  echo "uid=$(id -u)"
  echo "strategy=$E"
  echo "critical=$C"
  echo "whitelist=$(settings get system app_whiteList)"
  echo "underclock=$UC_SUMMARY"
  echo "uc_caps=$UC_NOW"
  echo "uc_request=$UC_REQUEST"
  echo "uc_error=$(cat "$DIR/uc.error" 2>/dev/null)"
  echo "memory_error=$(cat "$DIR/memory.error" 2>/dev/null)"
  grep -v "^boot " "$SUPPORTED" 2>/dev/null
} > "$DIR/status.tmp"
mv -f "$DIR/status.tmp" "$DIR/status.txt"
