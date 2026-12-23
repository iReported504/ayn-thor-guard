#!/system/bin/sh
# screen.sh - what is on each screen, for Thor Guard's watchdog. Started as root next to it.
# It writes screen.txt ("sync <cs>", "top <package> <uid>", "bottom <package> <uid>", "ime
# <package>"; "-" for the launcher or nothing) only when that changes, through a temporary file,
# and screen.beat ("beat <cs>") every second as a heartbeat. The watchdog only reads those two
# small files and never asks Android itself: asking can stall when memory runs out, and then the
# heartbeat stops and the watchdog knows the list may be old.
#
# Built like guard.sh: a sleeping logcat wakes it when an activity comes to the foreground, a tick
# loop beats every second, and one awk does the rest. It asks Android "cmd activity stack list"
# (each RootTask comes with its displayId: 0 is the top screen, any other display with a visible
# task is the bottom one) on each new activity, on the next tick, and every RESYNC ticks.
#
# For the PC tests: STACKCMD, IMECMD and EVENTS=0 (no logcat) can be given in the environment,
# and PKGLIST, OUT and BEAT moved.
DIR=${DIR:-$(cd "$(dirname "$0")" 2>/dev/null && pwd)}
[ -n "$DIR" ] || exit 1
export PATH=/system/bin:/system/xbin:/vendor/bin:$PATH
umask 022
PIDF=$DIR/screen.pid
STOP=$DIR/screen.stop
OUT=${OUT:-$DIR/screen.txt}
BEAT=${BEAT:-$DIR/screen.beat}
PKGLIST=${PKGLIST:-/data/system/packages.list}
STACKCMD=${STACKCMD:-cmd activity stack list}
IMECMD=${IMECMD:-settings get secure default_input_method}
EVENTS=${EVENTS:-1}
RESYNC=${RESYNC:-60}
# The protected packages: the same list the watchdog uses (watchdog_lib.sh, next to this file).
PROTECTED_PACKAGES=""
[ -f "${LIBDIR:-$DIR}/watchdog_lib.sh" ] && . "${LIBDIR:-$DIR}/watchdog_lib.sh"

if [ -f "$PIDF" ]; then
  OLD=$(cat "$PIDF" 2>/dev/null)
  if [ -n "$OLD" ] && grep -q "screen.sh" "/proc/$OLD/cmdline" 2>/dev/null; then
    exit 0
  fi
fi
echo $$ > "$PIDF"
rm -f "$STOP"
# Out of the reach of the kernel's OOM killer, like the watchdog (best effort).
echo -1000 2>/dev/null > /proc/$$/oom_score_adj

(
  WAIT=$DIR/screen.wait
  rm -f "$WAIT"
  mkfifo "$WAIT" 2>/dev/null && exec 4<> "$WAIT"
  pause() {
    read -t 1 -u4 _x 2>/dev/null
    [ $? -ge 128 ] || sleep 1
  }
  LP=""
  open_logcat() {
    if [ "$EVENTS" = 1 ]; then
      logcat -b events -v raw -T 1 -s wm_set_resumed_activity 2>/dev/null &
      LP=$!
    fi
  }
  open_logcat
  while [ ! -f "$STOP" ] && [ -f "$DIR/screen.sh" ]; do
    pause
    if [ -n "$LP" ] && ! kill -0 "$LP" 2>/dev/null; then
      open_logcat
      echo "#sync"
    fi
    echo "#tick"
  done
  [ -n "$LP" ] && kill "$LP" 2>/dev/null
  exec 4<&-
  rm -f "$WAIT"
) | awk -v out="$OUT" -v beat="$BEAT" -v pkglist="$PKGLIST" -v stackcmd="$STACKCMD 2>/dev/null" \
        -v imecmd="$IMECMD 2>/dev/null" -v resync="$RESYNC" -v prot="$PROTECTED_PACKAGES" '
  function full(c,   k, p, cl) {
    k = index(c, "/")
    if (k == 0) return c
    p = substr(c, 1, k - 1)
    cl = substr(c, k + 1)
    if (substr(cl, 1, 1) == ".") cl = p cl
    return p "/" cl
  }
  function now(   l, a) {
    l = ""
    getline l < "/proc/uptime"
    close("/proc/uptime")
    split(l, a, " ")
    split(a[1], a, ".")
    return a[1] a[2]
  }
  # packages.list, read again when a package is missing from it (installed since the last read),
  # at most once per pass.
  function loadpk(   line, f) {
    split("", U)
    while ((getline line < pkglist) > 0) {
      split(line, f, " ")
      if (f[1] ~ /^[A-Za-z0-9._]+$/ && f[2] ~ /^[0-9]+$/) U[f[1]] = f[2]
    }
    close(pkglist)
  }
  function uid(p) {
    if (!(p in U) && !reloaded) {
      loadpk()
      reloaded = 1
    }
    return (p in U) ? U[p] : "-"
  }
  # A package the watchdog may close: not protected (by name, or the keyboard), with a known uid of
  # 10000 or more (below that: the system and the AYN apps, like the panel of the dual-screen
  # assistant). Anything else is skipped and the next visible task on that screen is looked at.
  function ok(p,   u) {
    if (p == "" || p !~ /^[A-Za-z0-9._]+$/) return 0
    if (index(" " prot " " ime " ", " " p " ") > 0) return 0
    u = uid(p)
    if (u == "-" || u + 0 < 10000) return 0
    return 1
  }
  function sync(   line, disp, f, k, t, p, top, bot, tasks, txt) {
    top = ""
    bot = ""
    tasks = 0
    reloaded = 0
    split("", seen)
    # The keyboard first: it is never a candidate.
    ime = ""
    imecmd | getline ime
    close(imecmd)
    sub(/\/.*/, "", ime)
    if (ime !~ /^[A-Za-z0-9._]+$/) ime = "-"
    while ((stackcmd | getline line) > 0) {
      if (line ~ /^RootTask /) {
        disp = line
        sub(/.* displayId=/, "", disp)
        sub(/ .*/, "", disp)
        continue
      }
      if (line !~ /^ +taskId=[0-9]+: /) continue
      tasks++
      if (line !~ / visible=true/) continue
      split(line, f, " ")
      seen[full(f[2])] = 1
      p = f[2]
      sub(/\/.*/, "", p)
      t = ""
      k = index(line, "topActivity=ComponentInfo{")
      if (k > 0) {
        t = substr(line, k + 26)
        sub(/\}.*/, "", t)
        seen[full(t)] = 1
        sub(/\/.*/, "", t)
      }
      # The owner of the task is what holds the memory: it stays the candidate even with another
      # package as the top activity (a sign-in, a permission dialog). The top activity only counts
      # when the owner itself cannot be closed (the launcher hosting an app, the system).
      if (!ok(p)) {
        if (ok(t)) p = t
        else continue
      }
      if (disp == "0") {
        if (top == "") top = p
      } else if (bot == "") {
        bot = p
      }
    }
    close(stackcmd)
    if (tasks == 0) {
      # Android did not answer: the file stays as it is and it asks again on the next tick.
      recheck = 1
      return
    }
    txt = "top " (top == "" ? "- -" : top " " uid(top)) "\n" "bottom " (bot == "" ? "- -" : bot " " uid(bot)) "\n" "ime " ime
    if (txt != last) {
      print "sync " now() "\n" txt > (out ".tmp")
      close(out ".tmp")
      system("mv -f \"" out ".tmp\" \"" out "\"")
      last = txt
    }
  }
  BEGIN {
    loadpk()
    sync()
    print "beat " now() > beat
    close(beat)
  }
  /^\[/ {
    s = $0
    sub(/^\[[0-9]+,/, "", s)
    sub(/,.*/, "", s)
    if (!(full(s) in seen)) {
      sync()
      recheck = 1
    }
    next
  }
  /^#sync$/ {
    sync()
    next
  }
  /^#tick$/ {
    ticks++
    if (recheck || ticks % resync == 0) {
      recheck = 0
      sync()
    }
    print "beat " now() > beat
    close(beat)
    next
  }
'
rm -f "$PIDF" "$STOP"
exit 0
