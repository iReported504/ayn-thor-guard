#!/system/bin/sh
# memory_off.sh - turns the memory protection off: the freeze watchdog stops first, then lmkd goes
# back to how it ships.
DIR=$(cd "$(dirname "$0")" 2>/dev/null && pwd)
[ -n "$DIR" ] || exit 1
. "$DIR/common.sh"

# The lock is kept until lmkd is back as it ships, so that the check of every minute cannot start the
# watchdog again in between.
_h=0
wd_lock && _h=1
wd_stop held
memory_remove
[ $_h = 1 ] && wd_unlock
sh "$DIR/status.sh"
