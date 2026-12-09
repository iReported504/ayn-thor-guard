#!/system/bin/sh
# memory_off.sh - turns the memory protection off: lmkd goes back to how it ships.
DIR=$(cd "$(dirname "$0")" 2>/dev/null && pwd)
[ -n "$DIR" ] || exit 1
. "$DIR/common.sh"

memory_remove
sh "$DIR/status.sh"
