#!/system/bin/sh
# underclock_off.sh - turns the underclock off: gives each file its permissions and its stock cap back.
# If Thor Guard did not set the caps, it touches nothing.
DIR=$(cd "$(dirname "$0")" 2>/dev/null && pwd)
[ -n "$DIR" ] || exit 1
. "$DIR/common.sh"

uc_expire
if [ -f "$UC_MODES" ]; then
  uc_release "$(cat "$UC_MODES")"
  rm -f "$UC_MODES"
  uc_note "off"
fi
echo "off" > "$UC_STATE"
rm -f "$DIR/uc.error"
sh "$DIR/status.sh"
