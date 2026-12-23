# watchdog_lib.sh - the four pieces of Thor Guard's watchdog that the test version did
# with test helpers: closing every process of an app, the protected apps, the screen list and the
# watchdog's own protection from the kernel's OOM killer. Sourced by the watchdog; it does not run
# by itself. Shell builtins only in everything the watchdog calls while memory is low: no
# external program, no call to Android (it can stall when memory runs out).
#
# Roots can be moved for the PC tests: CGROOT (/sys/fs/cgroup), PKGLIST
# (/data/system/packages.list), SCREENF and BEATF (written by screen.sh).
CGROOT=${CGROOT:-/sys/fs/cgroup}
PKGLIST=${PKGLIST:-/data/system/packages.list}
SCREENF=${SCREENF:-$DIR/screen.txt}
BEATF=${BEATF:-$DIR/screen.beat}

# ---------------------------------------------------------------------------------------------
# Protected apps. Every uid below 10000 (the system and AYN's own apps: com.odin.* run as uid
# 1000) and these packages, whatever uid they have. The keyboard in use is added from screen.txt.
# The first three (and the keyboard) are essential: without their uids the watchdog cannot tell
# them apart in the background, so it does not close anything in the background (PROTOK=0).
PROTECTED_PACKAGES="com.android.launcher3 com.android.systemui com.thorguard.app com.android.permissioncontroller com.google.android.gms com.google.android.gsf android.ext.services"
ESSENTIAL_PACKAGES="com.android.launcher3 com.android.systemui com.thorguard.app"
PROTU=" "
PROTN=0
PROTOK=0

# uid_of PACKAGE: the package's uid from packages.list into UOF, or UOF empty. Reads a file only.
# UOF, not U: U is the watchdog's clock text, and a new keyboard (load_protected
# from screen_refresh) put a uid there for the rest of that reading's journal lines and notices.
uid_of() {
  UOF=""
  while read -r _p _u _rest; do
    if [ "$_p" = "$1" ]; then
      case "$_u" in ''|*[!0-9]*) return 1 ;; esac
      UOF=$_u
      return 0
    fi
  done 2>/dev/null < "$PKGLIST"
  return 1
}

# load_protected [KEYBOARD_PACKAGE]: PROTU = " uid uid ... " of the protected packages, PROTN how
# many were found, PROTOK=1 only if every essential one (and the keyboard, when given) was.
load_protected() {
  PROTU=" "
  PROTN=0
  PROTOK=1
  for _pk in $PROTECTED_PACKAGES $1; do
    [ "$_pk" = - ] && continue
    if uid_of "$_pk"; then
      PROTU="$PROTU$UOF "
      PROTN=$((PROTN + 1))
    else
      case " $ESSENTIAL_PACKAGES $1 " in
        *" $_pk "*) PROTOK=0 ;;
      esac
    fi
  done
}

# protected_uid UID: true when that uid must never be closed (also for anything that is not a
# plain number).
protected_uid() {
  case "$1" in
    ''|*[!0-9]*) return 0 ;;
  esac
  [ "$1" -lt 10000 ] && return 0
  case "$PROTU" in
    *" $1 "*) return 0 ;;
  esac
  return 1
}

# protected_package PACKAGE [KEYBOARD_PACKAGE]: true for a protected package by its name, which
# holds even when packages.list could not be read.
protected_package() {
  case " $PROTECTED_PACKAGES $2 " in
    *" $1 "*) return 0 ;;
  esac
  return 1
}

# ---------------------------------------------------------------------------------------------
# Closing a whole app. The kernel keeps every process of an app in /sys/fs/cgroup/uid_<uid>/
# pid_<pid>/, and uid_<uid>/cgroup.kill kills all of them with one write (seen on the Thor's 5.15
# kernel).

# uid_pids UID: the pids of that uid into PIDS (" pid pid ... "), and NPIDS; UPDIR, the folder
# of the first one (track reads only that folder while the app runs). Only whole numbers above 1
# are taken: the kernel gives nothing else, but a wrong file must never turn into "kill -9 -1" or
# "kill -9 0".
uid_pids() {
  PIDS=" "
  NPIDS=0
  UPDIR=""
  for _d in "$CGROOT/uid_$1"/pid_*; do
    [ -d "$_d" ] || continue
    while read -r _pp; do
      case "$_pp" in ''|*[!0-9]*) continue ;; esac
      [ "$_pp" -gt 1 ] || continue
      PIDS="$PIDS$_pp "
      NPIDS=$((NPIDS + 1))
      [ -n "$UPDIR" ] || UPDIR=$_d
    done 2>/dev/null < "$_d/cgroup.procs"
  done
}

# close_uid UID: closes every process of that uid. Refuses protected uids (returns 2). With
# cgroup.kill it is one write; without it (or if the write fails), kill -9 to each pid. CLOSED_BY
# says which way it went; NPIDS how many processes there were.
close_uid() {
  CLOSED_BY=""
  if protected_uid "$1"; then
    CLOSED_BY=refused
    return 2
  fi
  uid_pids "$1"
  [ $NPIDS -gt 0 ] || { CLOSED_BY=nothing; return 1; }
  if [ -w "$CGROOT/uid_$1/cgroup.kill" ] && echo 1 2>/dev/null > "$CGROOT/uid_$1/cgroup.kill"; then
    CLOSED_BY=cgroup
    return 0
  fi
  for _pp in $PIDS; do
    case "$_pp" in ''|*[!0-9]*) continue ;; esac
    [ "$_pp" -gt 1 ] || continue
    kill -9 "$_pp" 2>/dev/null
  done
  CLOSED_BY=kill
  return 0
}

# uid_alive UID: true while that uid still has a process.
uid_alive() {
  uid_pids "$1"
  [ $NPIDS -gt 0 ]
}

# ---------------------------------------------------------------------------------------------
# The screen list, written by screen.sh. screen.txt holds the content ("sync <cs>", "top <package>
# <uid>", "bottom <package> <uid>", "ime <package>"; "-" when that screen shows the launcher, a
# protected app or nothing); it is replaced whole (temporary file and mv), so a reading never sees
# half of it. screen.beat holds the tracker's heartbeat ("beat <cs>", every second while it is not
# stuck asking Android); it is written in place, so a reading can catch it empty.

SCR_TOP=-
SCR_TOPU=-
SCR_BOT=-
SCR_BOTU=-
SCR_IME=-
SCR_SYNC=0
SCR_BEAT=0
SCR_RAW=""
SCR_CHANGED=0

# read_screen: SCR_TOP, SCR_TOPU, SCR_BOT, SCR_BOTU, SCR_IME, SCR_SYNC and SCR_BEAT (cs). A reading
# that finds nothing (file missing, heartbeat caught empty) keeps the last good values; a missing
# heartbeat file only makes the list look old, as it should. With NOW_CS given (the watchdog's
# reading), the heartbeat file is read only when the last beat seen is more than 1 s old. The beat
# only moves forward, so a beat up to 1 s old already answers screen_stale (2 s) as the file would,
# and from 1 s on the file is read on every reading, before screen_stale can say "old".
read_screen() {
  # screen.txt is taken in one go (in blocks, not one byte per call) and parsed again only
  # when its text differs from the last list accepted; SCR_CHANGED=1 says this reading brought a
  # new list. A list caught changing between the two reads is simply parsed again next time. The
  # heartbeat file is read in one go as well. Both are checked with -f first (one stat, cheaper than
  # sending errors to /dev/null): screen.sh replaces screen.txt with mv and rewrites screen.beat in
  # place, so once written neither path is ever missing.
  SCR_CHANGED=0
  _r=""
  [ -f "$SCREENF" ] && _r=$(< "$SCREENF")
  if [ -n "$_r" ] && [ "$_r" != "$SCR_RAW" ]; then
    _t=""
    _tu=""
    _b=""
    _bu=""
    _i=""
    _s=""
    while read -r _k _x _y; do
      case $_k in
        top) _t=$_x; _tu=$_y ;;
        bottom) _b=$_x; _bu=$_y ;;
        ime) _i=$_x ;;
        sync) _s=$_x ;;
      esac
    done 2>/dev/null < "$SCREENF"
    if [ -n "$_t" ] && [ -n "$_b" ]; then
      SCR_TOP=$_t
      SCR_TOPU=${_tu:--}
      SCR_BOT=$_b
      SCR_BOTU=${_bu:--}
      SCR_IME=${_i:--}
      case "$_s" in ''|*[!0-9]*) ;; *) SCR_SYNC=$_s ;; esac
      SCR_RAW=$_r
      SCR_CHANGED=1
    fi
  fi
  if [ -n "$1" ] && [ "$SCR_BEAT" -gt 0 ] && [ $(($1 - SCR_BEAT)) -le 100 ]; then return; fi
  _v=""
  [ -f "$BEATF" ] && _v=$(< "$BEATF")
  _v=${_v#"beat "}
  case "$_v" in ''|*[!0-9]*) ;; *) SCR_BEAT=$_v ;; esac
}

# screen_stale NOW_CS [MAX_CS]: true when the tracker's heartbeat is older than MAX_CS (200 by
# default) or never seen: the list may be old (the tracker is stuck asking Android, or dead).
screen_stale() {
  [ "$SCR_BEAT" -gt 0 ] || return 0
  [ $(($1 - SCR_BEAT)) -gt "${2:-200}" ]
}

# ---------------------------------------------------------------------------------------------
# The screens without the list (fallback). When screen.sh is stuck, dead or never wrote anything,
# the apps on screen still show in the kernel: their oom_score_adj is 0 (the one with the focus)
# to 101 (visible on the other screen), as Android last set it. Only procfs reads, which never
# block. Isolated processes (uid 90000 and up: Chrome's renderers) and protected uids do not count.
PROCROOT=${PROCROOT:-/proc}

# visible_scan: NV visible apps, by uid, in VU[i] (uid), VA[i] (lowest adj) and VS[i] (start time
# of its oldest process, in clock ticks since boot).
visible_scan() {
  NV=0
  for _d in "$PROCROOT"/[0-9]*; do
    _a=""
    read -r _a 2>/dev/null < "$_d/oom_score_adj"
    case "$_a" in ''|-*|*[!0-9]*) continue ;; esac
    [ "$_a" -le 101 ] || continue
    _u=""
    while read -r _k _v _w; do
      if [ "$_k" = Uid: ]; then _u=$_v; break; fi
    done 2>/dev/null < "$_d/status"
    case "$_u" in ''|*[!0-9]*) continue ;; esac
    [ "$_u" -ge 10000 ] && [ "$_u" -lt 90000 ] || continue
    protected_uid "$_u" && continue
    _l=""
    read -r _l 2>/dev/null < "$_d/stat"
    _l=${_l##*) }
    _st=""
    _n=0
    # Split without file name expansion: a process name can hold any character, even a pattern
    # that would expand to thousands of paths and slow every scan down.
    set -f
    for _f in $_l; do
      _n=$((_n + 1))
      if [ $_n = 20 ]; then _st=$_f; break; fi
    done
    set +f
    case "$_st" in ''|*[!0-9]*) continue ;; esac
    _i=0
    while [ $_i -lt $NV ] && [ "${VU[_i]}" != "$_u" ]; do _i=$((_i + 1)); done
    if [ $_i = $NV ]; then
      VU[NV]=$_u
      VA[NV]=$_a
      VS[NV]=$_st
      NV=$((NV + 1))
    else
      [ "$_a" -lt "${VA[_i]}" ] && VA[_i]=$_a
      [ "$_st" -lt "${VS[_i]}" ] && VS[_i]=$_st
    fi
  done
}

# visible_pick KNOWN_TOP_UID: from the last visible_scan, FB_TOP and FB_BOT (uids, or empty).
# The known top app stays on top if it is still visible; otherwise the oldest visible app is the
# top one. The newest other visible app is the bottom one: an app opened a moment ago that is not
# the known game counts as the bottom app (rule A5 of the plan).
visible_pick() {
  FB_TOP=""
  FB_BOT=""
  _i=0
  while [ $_i -lt $NV ]; do
    [ "${VU[_i]}" = "$1" ] && FB_TOP=$1
    _i=$((_i + 1))
  done
  if [ -z "$FB_TOP" ]; then
    _best=""
    _i=0
    while [ $_i -lt $NV ]; do
      if [ -z "$_best" ] || [ "${VS[_i]}" -lt "$_best" ]; then
        _best=${VS[_i]}
        FB_TOP=${VU[_i]}
      fi
      _i=$((_i + 1))
    done
  fi
  _best=""
  _i=0
  while [ $_i -lt $NV ]; do
    if [ "${VU[_i]}" != "$FB_TOP" ] && { [ -z "$_best" ] || [ "${VS[_i]}" -gt "$_best" ]; }; then
      _best=${VS[_i]}
      FB_BOT=${VU[_i]}
    fi
    _i=$((_i + 1))
  done
}

# ---------------------------------------------------------------------------------------------
# The watchdog's own protection: out of the reach of the kernel's OOM killer. Returns 1 (and
# OOMADJ keeps what is there) if the kernel did not take it. $$ is the script's own pid even in a
# subshell, so each process of the watchdog calls this in its main shell; children inherit it.
protect_self() {
  echo -1000 2>/dev/null > /proc/$$/oom_score_adj
  OOMADJ=""
  read -r OOMADJ 2>/dev/null < /proc/$$/oom_score_adj
  [ "$OOMADJ" = "-1000" ]
}
