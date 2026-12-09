#!/system/bin/sh
# sentinel.sh - runs while something is on and checks every 15 seconds whether the app is still
# installed. If it is uninstalled, or has its data cleared, with something on, nobody else could
# turn it off: the sentinel does, and removes Thor Guard's changes. With nothing on, it ends.
DIR=$(cd "$(dirname "$0")" 2>/dev/null && pwd)
[ -n "$DIR" ] || exit 1
. "$DIR/common.sh"

sentinel_running && exit 0
echo $$ > "$DIR/sentinel.pid"

# Each pass uses only commands built into the shell. The wait too: it is a read with a timeout on
# a named pipe nobody writes to, so it does not start a "sleep" every 15 seconds. The pipe is
# opened once and stays valid even if the folder is deleted.
WAIT=$DIR/sentinel.wait
rm -f "$WAIT"
mkfifo "$WAIT" 2>/dev/null && exec 4<> "$WAIT"
pause() {
  read -t 15 -u4 _x 2>/dev/null
  # 128 or more means "timed out", which is what is wanted. If the pipe fails, it sleeps.
  [ $? -ge 128 ] || sleep 15
}
uc_expire
MEM=0
UCM=""
while [ -f "$DIR/sentinel.sh" ]; do
  MEM=0
  [ -f "$DIR/memory.on" ] && MEM=1
  UCM=""
  [ -f "$UC_MODES" ] && UCM=$(< "$UC_MODES")
  if ! anything_on; then
    rm -f "$DIR/sentinel.pid" "$WAIT"
    exit 0
  fi
  pause
done

# The app's folder is gone. What follows uses only what this script holds in memory.
[ "$MEM" = 1 ] && memory_remove
[ -n "$UCM" ] && uc_release "$UCM"
# The cleaner's list is given back by the watcher, which also notices that the folder is missing.
exit 0
