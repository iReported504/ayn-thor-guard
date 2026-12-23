#!/system/bin/sh
# rearm.sh - stops the watcher, the sentinel and the freeze watchdog and starts them again. The app
# uses it when it brings new scripts: the ones running have the old code in memory.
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

# The two watchdogs one after the other, so that one of them is always watching; the screen list
# too. Only with Memory applied: without it they must not run.
if [ -f "$DIR/memory.on" ]; then
  wd_restart all
else
  wd_stop
fi

anything_on && sentinel_start
exit 0
