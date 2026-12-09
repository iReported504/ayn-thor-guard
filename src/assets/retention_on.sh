#!/system/bin/sh
# retention_on.sh - turns retention on: starts the watcher guard.sh.
DIR=$(cd "$(dirname "$0")" 2>/dev/null && pwd)
[ -n "$DIR" ] || exit 1
. "$DIR/common.sh"

# Before touching anything: the Android framework and AYN's assistant have to be the tested ones,
# because what the "app_whiteList" list does depends on them.
if [ "$(supported retention)" != "ok" ]; then
  sh "$DIR/status.sh"
  exit 3
fi

nohup setsid sh "$DIR/guard.sh" > /dev/null 2>&1 < /dev/null &
sleep 1
sentinel_start
sh "$DIR/status.sh"
