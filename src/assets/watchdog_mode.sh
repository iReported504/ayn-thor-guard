#!/system/bin/sh
# watchdog_mode.sh - the app has written a new mode in watchdog.mode (nolimit, line512 or prudent):
# the two watchdogs start again with it, one after the other, so that one is always watching.
# With Memory off nothing runs and the mode is read on the next start.
DIR=$(cd "$(dirname "$0")" 2>/dev/null && pwd)
[ -n "$DIR" ] || exit 1
. "$DIR/common.sh"

wd_restart
sh "$DIR/status.sh"
