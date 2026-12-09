#!/system/bin/sh
# retention_off.sh - turns retention off: stops the watcher and leaves AYN's list as it was before
# it was turned on.
DIR=$(cd "$(dirname "$0")" 2>/dev/null && pwd)
[ -n "$DIR" ] || exit 1
. "$DIR/common.sh"

if [ -f "$DIR/guard.pid" ]; then
  : > "$DIR/guard.stop"
  N=0
  while [ -f "$DIR/guard.pid" ] && [ $N -lt 10 ]; do
    sleep 1
    N=$((N + 1))
  done
  if [ -f "$DIR/guard.pid" ]; then
    # It did not stop by itself: it is killed. The stop marker stays a few seconds so its loop sees it.
    OLD=$(cat "$DIR/guard.pid" 2>/dev/null)
    if [ -n "$OLD" ] && grep -q "guard.sh" "/proc/$OLD/cmdline" 2>/dev/null; then
      kill "$OLD" 2>/dev/null
    fi
    rm -f "$DIR/guard.pid"
    sleep 4
  fi
fi
# With or without a watcher, the list goes back to how it was.
SAVED=$(tr -cd 'A-Za-z0-9._,' < "$DIR/whitelist.saved" 2>/dev/null)
whitelist_restore
rm -f "$DIR/guard.stop" "$DIR/whitelist.saved"
echo "stopped" > "$DIR/guard.state"
sh "$DIR/status.sh"
