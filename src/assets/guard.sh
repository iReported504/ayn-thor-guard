#!/system/bin/sh
# guard.sh - watcher of the retention function. retention_on.sh starts it as root.
# It keeps in AYN's "app_whiteList" setting the apps that are visible on each screen. With that,
# AYN's Clean Memory button does not close them. On stop, it leaves the list as it was before it
# started. If the app is uninstalled, it stops by itself.
#
# It does not poll all the time. Android writes to its event log every time an activity comes to
# the foreground: a logcat sleeps waiting for that event and only then is the screen content asked
# for. It also asks once a minute, in case an event was lost.
DIR=$(cd "$(dirname "$0")" 2>/dev/null && pwd)
[ -n "$DIR" ] || exit 1
. "$DIR/common.sh"
TICK=3
STOP=$DIR/guard.stop
STATE=$DIR/guard.state
PIDF=$DIR/guard.pid
JOURNAL=$DIR/guard.log

if [ -f "$PIDF" ]; then
  OLD=$(cat "$PIDF" 2>/dev/null)
  if [ -n "$OLD" ] && grep -q "guard.sh" "/proc/$OLD/cmdline" 2>/dev/null; then
    exit 0
  fi
fi
echo $$ > "$PIDF"
rm -f "$STOP"

# If AYN or the user already had apps on the list, they are respected while the watcher runs and
# given back on stop.
whitelist_save

# The journal keeps only the changes of the list. It is trimmed on start.
if [ -f "$JOURNAL" ]; then
  tail -n 60 "$JOURNAL" > "$JOURNAL.tmp" 2>/dev/null && mv -f "$JOURNAL.tmp" "$JOURNAL"
fi
echo "$(date '+%m-%d %H:%M:%S') started" >> "$JOURNAL"

# Three parts that write to and read from the same pipe.
# - A sleeping logcat that emits a line every time Android brings an activity to the foreground.
# - A loop that sends a "#tick" every TICK seconds. Waiting starts no process: it is a read with a
#   timeout on a named pipe nobody writes to.
# - A single awk that lives the whole time: it decides when to ask what is on screen, writes AYN's
#   setting only when the list changes, and the state file when it changes and every three ticks,
#   as a heartbeat for the app.
(
  WAIT=$DIR/guard.wait
  rm -f "$WAIT"
  mkfifo "$WAIT" 2>/dev/null && exec 4<> "$WAIT"
  pause() {
    read -t "$TICK" -u4 _x 2>/dev/null
    # 128 or more means "timed out", which is what is wanted. If the pipe fails, it sleeps.
    [ $? -ge 128 ] || sleep "$TICK"
  }
  open_logcat() {
    logcat -b events -v raw -T 1 -s wm_set_resumed_activity 2>/dev/null &
    LP=$!
  }
  MODE=events
  FAILS=0
  open_logcat
  while [ ! -f "$STOP" ] && [ -f "$DIR/guard.sh" ]; do
    pause
    if [ "$MODE" = events ]; then
      if kill -0 "$LP" 2>/dev/null; then
        FAILS=0
        print "#tick"
      else
        # The logcat ended and an event may have been lost: ask now. Another one is opened; if
        # three in a row do not last even one tick, it switches to always asking, like the first
        # version did.
        FAILS=$((FAILS + 1))
        if [ $FAILS -ge 3 ]; then
          MODE=polling
          print "#polling"
        else
          open_logcat
        fi
        print "#sync"
      fi
    else
      print "#sync"
    fi
  done
  kill "$LP" 2>/dev/null
  exec 4<&-
  rm -f "$WAIT"
) | awk -v state="$STATE" -v pid="$$" -v saved="$SAVED" -v journal="$JOURNAL" '
  # "package/.Class" or "package/package.Class" -> always the long form, so they can be compared.
  function full(c,   k, p, cl) {
    k = index(c, "/")
    if (k == 0) return c
    p = substr(c, 1, k - 1)
    cl = substr(c, k + 1)
    if (substr(cl, 1, 1) == ".") cl = p cl
    return p "/" cl
  }
  function note(c,   k, p) {
    if (c !~ /^[A-Za-z0-9._]+\/[A-Za-z0-9._$]+$/) return
    seen[full(c)] = 1
    k = index(c, "/")
    p = substr(c, 1, k - 1)
    if (p != "com.android.launcher3" && p != "com.android.systemui") vis[p] = 1
  }
  # Asks Android which tasks are visible and rebuilds the list. One line per task:
  # "  taskId=260: package/Class bounds=... visible=true topActivity=ComponentInfo{package/Class}"
  # The package of the task and the one of the activity on top of it are protected (they can differ).
  function sync(reason,   line, tasks, f, k, t, n, m, i, j, v, p, s, list, out, prev) {
    split("", vis)
    split("", fresh)
    tasks = 0
    while ((QUERY | getline line) > 0) {
      if (line !~ /^ +taskId=[0-9]+: /) continue
      tasks++
      if (line !~ / visible=true/) continue
      split(line, f, " ")
      fresh[f[2]] = 1
      k = index(line, "topActivity=ComponentInfo{")
      if (k > 0) {
        t = substr(line, k + 26)
        sub(/\}.*/, "", t)
        fresh[t] = 1
      }
    }
    close(QUERY)
    if (tasks == 0) {
      # Android did not answer. The list is left as it is and asked again on the next tick.
      recheck = 1
      return
    }
    split("", seen)
    for (s in fresh) note(s)
    # This app is always there: if "clear all" force-stopped it, Android would leave it stopped
    # and would no longer notify it when the console reboots.
    n = 0
    list[++n] = "com.thorguard.app"
    m = split(saved, p, ",")
    for (i = 1; i <= m; i++) {
      if (p[i] ~ /^[A-Za-z0-9._]+$/) list[++n] = p[i]
    }
    for (s in vis) list[++n] = s
    # Sort (they are few) and drop the repeated ones.
    for (i = 2; i <= n; i++) {
      v = list[i]
      j = i - 1
      while (j >= 1 && list[j] > v) {
        list[j + 1] = list[j]
        j--
      }
      list[j + 1] = v
    }
    out = ""
    prev = ""
    for (i = 1; i <= n; i++) {
      if (list[i] != prev) {
        out = out (out == "" ? "" : ",") list[i]
        prev = list[i]
      }
    }
    if (out != last) {
      system("settings put system app_whiteList \"" out "\"")
      last = out
      heartbeat()
      system("echo \"$(date \"+%m-%d %H:%M:%S\") " reason ": " out "\" >> \"" journal "\"")
    }
  }
  function heartbeat() {
    print "running " pid " " last > state
    close(state)
  }
  BEGIN {
    QUERY = "cmd activity stack list 2>/dev/null"
    since = 0
    sync("start")
    heartbeat()
  }
  # Event from Android: "[0,package/.Class,reason]". If that activity was already visible (it
  # happens every time the other screen is touched), nothing has changed and nothing is asked.
  /^\[/ {
    s = $0
    sub(/^\[[0-9]+,/, "", s)
    sub(/,.*/, "", s)
    if (!(full(s) in seen)) {
      if (since >= 1) {
        sync("event")
        since = 0
      }
      # And once more on the next tick, with the screen already settled.
      recheck = 1
    }
    next
  }
  /^#polling$/ {
    system("echo \"$(date \"+%m-%d %H:%M:%S\") no events from Android: asking every 3 s\" >> \"" journal "\"")
    next
  }
  /^#tick$/ || /^#sync$/ {
    ticks++
    since++
    if ($0 == "#sync" || recheck || ticks % 20 == 0) {
      recheck = 0
      sync("resync")
      since = 0
    }
    if (ticks % 3 == 0) heartbeat()
    next
  }
'

whitelist_restore
rm -f "$PIDF" "$STOP"
if [ -d "$DIR" ]; then
  echo "stopped" > "$STATE" 2>/dev/null
  echo "$(date '+%m-%d %H:%M:%S') stopped" >> "$JOURNAL" 2>/dev/null
fi
exit 0
