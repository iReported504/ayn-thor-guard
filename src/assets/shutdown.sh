#!/system/bin/sh
# shutdown.sh - the app runs it when the console shuts down or reboots.
# It removes what would survive the reboot: the lmkd settings and the cleaner's list. That way the
# console always boots unmodified, also after a system update. At boot, the app checks the console
# and only then turns back on what was on.
# The underclock does not need removing: the files in /sys go back to their value on a reboot.
# The freeze watchdog is only processes: it is told to stop, without waiting (the reboot ends it
# anyway, and the app gives this script three seconds).
DIR=$(cd "$(dirname "$0")" 2>/dev/null && pwd)
[ -n "$DIR" ] || exit 1
. "$DIR/common.sh"

for _w in watchdog watchdog_twin screen; do
  : > "$DIR/$_w.stop"
  wd_wake $_w
done

# The cleaner's list goes first: giving it back is quick, and removing lmkd's settings ends with a
# wait of up to a few seconds that the console may not leave time for (seen once: it went down
# during that wait and the list was not given back).
if [ -f "$DIR/guard.pid" ] || [ -f "$DIR/whitelist.saved" ]; then
  : > "$DIR/guard.stop"
  # The watcher is a pipe of several processes, and awk is the one that writes the list. All of
  # them go before the list is given back, and a write already under way is let finish first.
  # Before, only the first process was stopped, and awk could write the list again in the seconds
  # before the reboot (seen once: after a normal reboot the list still had Thor Guard in it).
  for _p in $(ps -A -o PID,ARGS 2>/dev/null | grep -E "$DIR/guard\.(sh|state)" | grep -v grep | awk '{print $1}'); do
    kill "$_p" 2>/dev/null
  done
  _n=0
  while [ $_n -lt 10 ] && ps -A -o ARGS 2>/dev/null | grep -v grep | grep -q "app_whiteList"; do
    sleep 0.1
    _n=$((_n + 1))
  done
  rm -f "$DIR/guard.pid"
  SAVED=$(tr -cd 'A-Za-z0-9._,' < "$DIR/whitelist.saved" 2>/dev/null)
  whitelist_restore
  rm -f "$DIR/whitelist.saved"
  echo "stopped" > "$DIR/guard.state"
fi

# What lmkd really reads is checked, not only the marker.
if [ -f "$DIR/memory.on" ] || ! memory_clean; then
  memory_remove no_reload
fi
: > "$DIR/shutdown.done"
