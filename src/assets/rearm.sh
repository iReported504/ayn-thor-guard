#!/system/bin/sh
# rearm.sh - stops the watcher and the sentinel and starts them again. The app uses it when it
# brings new scripts: the ones running have the old code in memory.
DIR=$(cd "$(dirname "$0")" 2>/dev/null && pwd)
[ -n "$DIR" ] || exit 1
. "$DIR/common.sh"

if sentinel_running; then
  kill "$(cat "$DIR/sentinel.pid")" 2>/dev/null
  rm -f "$DIR/sentinel.pid"
fi

if [ -f "$DIR/guard.pid" ]; then
  : > "$DIR/guard.stop"
  N=0
  while [ -f "$DIR/guard.pid" ] && [ $N -lt 10 ]; do
    sleep 1
    N=$((N + 1))
  done
  if [ -f "$DIR/guard.pid" ]; then
    OLD=$(cat "$DIR/guard.pid" 2>/dev/null)
    if [ -n "$OLD" ] && grep -q "guard.sh" "/proc/$OLD/cmdline" 2>/dev/null; then
      kill "$OLD" 2>/dev/null
    fi
    rm -f "$DIR/guard.pid"
    sleep 4
    rm -f "$DIR/guard.stop"
  fi
  nohup setsid sh "$DIR/guard.sh" > /dev/null 2>&1 < /dev/null &
  sleep 1
fi

anything_on && sentinel_start
exit 0
