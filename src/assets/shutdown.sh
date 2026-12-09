#!/system/bin/sh
# shutdown.sh - the app runs it when the console shuts down or reboots.
# It removes what would survive the reboot: the lmkd settings and the cleaner's list. That way the
# console always boots unmodified, also after a system update. At boot, the app checks the console
# and only then turns back on what was on.
# The underclock does not need removing: the files in /sys go back to their value on a reboot.
DIR=$(cd "$(dirname "$0")" 2>/dev/null && pwd)
[ -n "$DIR" ] || exit 1
. "$DIR/common.sh"

# What lmkd really reads is checked, not only the marker.
if [ -f "$DIR/memory.on" ] || ! memory_clean; then
  memory_remove no_reload
fi

if [ -f "$DIR/guard.pid" ] || [ -f "$DIR/whitelist.saved" ]; then
  : > "$DIR/guard.stop"
  OLD=$(cat "$DIR/guard.pid" 2>/dev/null)
  if [ -n "$OLD" ] && grep -q "guard.sh" "/proc/$OLD/cmdline" 2>/dev/null; then
    kill "$OLD" 2>/dev/null
  fi
  rm -f "$DIR/guard.pid"
  SAVED=$(tr -cd 'A-Za-z0-9._,' < "$DIR/whitelist.saved" 2>/dev/null)
  whitelist_restore
  rm -f "$DIR/whitelist.saved"
  echo "stopped" > "$DIR/guard.state"
fi
: > "$DIR/shutdown.done"
