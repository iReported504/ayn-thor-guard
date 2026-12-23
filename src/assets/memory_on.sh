#!/system/bin/sh
# memory_on.sh - turns the memory protection on.
# It changes two settings of lmkd (Android's low memory killer) so it only closes background
# processes: old strategy and floor 201. What is on screen has 200 or less.
# Then it starts the freeze watchdog, which only runs while those settings are applied.
DIR=$(cd "$(dirname "$0")" 2>/dev/null && pwd)
[ -n "$DIR" ] || exit 1
. "$DIR/common.sh"

# Before touching anything: this console's lmkd and its stock settings have to be the tested ones.
if [ "$(supported memory)" != "ok" ]; then
  sh "$DIR/status.sh"
  exit 3
fi

if ! memory_set; then
  if ! memory_apply; then
    # Nothing stays half applied: whatever memory_apply set is removed the way Memory off removes
    # it (memory_off.sh, which also clears memory.error), and then the error is noted.
    sh "$DIR/memory_off.sh"
    echo "lmkd_not_applied" > "$DIR/memory.error"
    sh "$DIR/status.sh"
    exit 4
  fi
fi
: > "$DIR/memory.on"
rm -f "$DIR/memory.error"
sentinel_start
wd_start memory_on
sh "$DIR/status.sh"
