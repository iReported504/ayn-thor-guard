#!/system/bin/sh
# watchdog.sh - Thor Guard's freeze watchdog.
# One file for the app and for the test version.
# PLATFORM=root (the default) is the app's: started as root by memory_on.sh, it reads what is on
# each screen from screen.txt (written by screen.sh), closes a whole app through its cgroup
# (watchdog_lib.sh), never touches a protected app, keeps itself out of the kernel OOM killer's
# reach and leaves one line per close in watchdog.closed for the app's notice. The mode comes from
# watchdog.mode: nolimit (only the net: everything on screen is closed below 60 MiB of margin),
# line512 (the 512 MiB line) or prudent (line512 plus the patient line at 1 GiB). Rule E's
# threshold is 65536 KiB per 0.1 s (640 MiB/s; chosen from the PC simulation).
# PLATFORM=test is the test version (it has to be asked for): it runs on the console as the adb
# shell user with run-as helpers for debuggable test apps, takes the candidates on the command
# line and keeps its logs in /data/local/tmp/ramlog. The PC dry runs use it too.
#
# Readings are cheap. The files read on every reading are taken in one go with "$(< file)" (read
# inside the shell, no fork, in blocks; a missing file gives an empty word and a warning, not an
# error): /proc/meminfo in mem(), /proc/uptime in now(), screen.txt and screen.beat in
# read_screen. The read builtin would ask the kernel for one byte per call (mksh in line mode),
# about 4 ms per reading with memory low. An app's pids come from the one cgroup folder where it
# was found (track), and the screen slots are set again only when the list changed
# (screen_refresh).
#
# The patient line ("prudent" mode) is at PLINE (default 1048576 kB of margin): when the margin
# has stayed below it for PWAIT cs in a row (readings no more than 2 s apart), patient step 1 (the
# bottom app and the background newcomers, like rule E's step 1, which also counts for ROUNDMEM);
# PWAIT cs later, if still below, patient step 2 (with PGAME=1 every app on screen, the game too;
# with PGAME=0 nothing more). It only acts above the 512 line, outside COOL and in the main watchdog
# (the twin stays the emergency net), and its orders never set COOL. PWAIT=0 (default) turns it off.
#
# The 512 line closes in a fixed order, the game last, without measuring or choosing.
#
# One number, the margin: free swap + the RAM available above its usual floor (150 MiB). The
# console freezes when it reaches 0 (swap 0 with the RAM at its floor).
# 1. The line is 512 MiB (with 400 MiB the fastest fall left too little). With
#    the margin below it, everything that is not the top-screen app is closed first: the
#    bottom-screen app (BOTTOM=<package>) and the background processes that started in the
#    last 30 s with oom_score_adj >= 250 (the ones lmkd would kill anyway).
#    On the first reading when the margin is falling (>= 16 MiB lower than the reading before),
#    else on the second reading in a row. Readings are 0.1 s apart while the free swap is below
#    768 MiB, 0.25 s below 1 GiB, 0.5 s below 3 GiB and 2 s above. The cadence follows the free
#    swap, not the margin (chosen after test K3, without Swap 4G): the margin
#    can be mostly free RAM, which a load eats at RAM speed (up to ~10 GiB/s measured), so with a
#    cadence set by the margin a burst crossed the line between two readings 0.5 s apart.
#    Rule E (two readings ahead, chosen after the console test): with the
#    free swap below the line, a fall at RAM speed that would cross the line within two more
#    readings starts step 1 before the line is crossed (the bottom app and the background
#    newcomers only, never the top app). See EARLYH below.
# 2. 0.3 s after that, if the margin is still below the line and not rising, the top app is
#    closed too. With nothing to close in step 1 (no bottom app, no such background process),
#    the top app is closed at once. A step 1 counts for 1 s: if its close takes the margin
#    above the line and the margin comes back below it within that second, the 0.3 s are not
#    started again (they were, in the PC dry run s48 with the twin alone: the small bottom
#    app's memory lifted the margin over the line for a moment, and the top app was closed
#    0.65 s after step 1 instead of 0.3 s, with the swap at 0).
# 3. Below the last line (128 MiB) there is no order: every app on screen is closed on that
#    reading. A fall fast enough to get there before step 2 (over ~1.2 GiB/s, twice the fastest
#    measured near the edge) would reach 0 first. With 256 MiB a late reading during a fast
#    load of the bottom app closed the top app too, before the bottom app's memory was back
#    (PC dry run s33).
# 4. After the top app is closed, 1.5 s before it can act again.
# Nothing is measured and nobody is chosen: no app sizes, no growth. The order needs only to
# know which app is on the bottom screen. Why this order (PC dry runs, 45 scenarios and s48,
# and the goal: the 2-minute freeze must never happen, a stall of 1 to 5 s is
# acceptable): closing both apps at once left the most margin but always closed the game;
# this order kept the top app in 22 of the 27 two-app scenarios and never reached swap 0
# (190 MiB left in its worst case: the top app loading at 680 MiB/s with a small app below,
# about 320 MiB used after crossing the line).
# A decision is never taken on a reading older than 0.5 s: if the watchdog was held up in
# between (paused, or waiting on something), it reads again first, and the age is checked
# again right before each close order. No close is waited for: the orders go out and the
# readings go on; an app seen gone is logged then.
#
# Never touched in step 1: the launcher, SystemUI, the keyboard, Thor Guard and anything below
# adj 250 (visible, perceptible like music, system). The real watchdog kills as root (kill -9,
# as lmkd does); this test can only ask Android ("am kill", which closes those at adj >= 500)
# and logs the rest as avalanche_would_kill_root. AVKILLERS=<package>... gives debuggable test
# apps a pre-armed killer, as root would have.
#
# The net is this same file run a second time (in the test version, under a name that starts
# with "backup"): a twin with the same rules, running at the same time. Whichever reads first sends the order,
# and if one of the two is stopped, stuck or gone the other one is already doing the whole
# job. The twin leaves the background processes alone and, with nothing of its own to close
# in step 1, still waits the 0.3 s (the main one may be closing background processes). Each
# counts the 0.3 s from its own step 1 or from the moment it sees an app gone, whichever is
# later, so an app the other one has just closed is not taken for "nothing to close" (in the
# first PC dry run that closed the top app 0.05 s after the twin had closed the bottom one).
#
# The test apps are killed through one run-as helper per app, started at the beginning and
# waiting on a pipe, so no process starts at the critical moment. A known pid is checked by its
# start time (/proc/<pid>/stat, which never blocks) on every reading and again before its order
# goes out. A missing candidate is looked up by name only while the free swap is above 1 GiB, at
# most every 5 s: that reads every process's cmdline, and the cmdline of an app that maps
# memory under pressure can block (batch H, H3). A failed /proc/meminfo reading is skipped (it
# never counts as low memory) and a change of the swap total (AYN's Swap 4G) resets the state.
#
# Usage: adb shell "BOTTOM=<package> setsid nohup sh /data/local/tmp/ramlog/watchdog.sh <close|dry> <package>... > /dev/null 2>&1 < /dev/null &"
# Stop: adb shell touch /data/local/tmp/ramlog/stop_watchdog (the twin: stop_backup).
# Log: watchdog_<stamp>.txt (the twin: backup_<stamp>.txt).
# Dry runs: MEMINFO=<file> replaces /proc/meminfo, and FAKEFP=<dir> takes each candidate's pid
# from <dir>/<package>.pid (empty file = app not running).
MODE=${1:?close or dry}
shift
PLATFORM=${PLATFORM:-root}
D=/data/local/tmp/ramlog
MEMINFO=${MEMINFO:-/proc/meminfo}
FAKEFP=${FAKEFP:-}
WDMODE=line512
OOMADJ=-
if [ "$PLATFORM" = root ]; then
  # The app's folder: this file's folder (DIR in the environment for the PC tests).
  D=${DIR:-$(cd "${0%/*}" 2>/dev/null && pwd)}
  [ -n "$D" ] || exit 1
  DIR=$D
  . "${LIBDIR:-$D}/watchdog_lib.sh" || exit 1
  # Main watchdog or twin: the app starts this same file twice, the twin with WDROLE=twin.
  if [ "${WDROLE:-main}" = twin ]; then
    TWIN=1; TAG=watchdog_twin; K=b
  else
    TWIN=0; TAG=watchdog; K=v
  fi
  PIDF=$D/$TAG.pid
  if [ -f "$PIDF" ]; then
    _o=""
    read -r _o 2>/dev/null < "$PIDF"
    if [ -n "$_o" ] && [ "$_o" != $$ ] && grep -q "watchdog" "/proc/$_o/cmdline" 2>/dev/null; then
      exit 0
    fi
  fi
  echo $$ > "$PIDF"
  OUT=$D/$TAG.log
  # The journal keeps events only and is trimmed on start (and every 30 min while at rest).
  if [ -f "$OUT" ]; then
    tail -n 400 "$OUT" > "$OUT.tmp" 2>/dev/null && mv -f "$OUT.tmp" "$OUT"
  fi
  STOPF=$D/$TAG.stop
  STATEF=$D/$TAG.state
  CLOSEDF=$D/watchdog.closed
  _m=""
  read -r _m 2>/dev/null < "$D/watchdog.mode"
  case "$_m" in nolimit|line512|prudent) WDMODE=$_m ;; esac
  MEMT=-
  SWAPT=-
  while read -r _k _v _u; do
    case $_k in MemTotal:) MEMT=$_v ;; SwapTotal:) SWAPT=$_v ;; esac
  done 2>/dev/null < $MEMINFO
else
  mkdir -p $D
  # Main watchdog or twin, by the name this file was started under.
  case ${0##*/} in
    backup*) TWIN=1; TAG=backup; K=b ;;
    *) TWIN=0; TAG=watchdog; K=v ;;
  esac
  OUT=$D/${TAG}_$(date +%Y%m%d_%H%M%S).txt
  STOPF=$D/stop_$TAG
fi
# The modes. In the test version WDMODE stays line512 and everything comes from the environment,
# as before. PRUDENT_WAIT_CS = the patient line's wait in "prudent": 300 cs (3 s).
PRUDENT_WAIT_CS=${PRUDENT_WAIT_CS:-300}
case $WDMODE in
  nolimit)
    LINE=${LINE:-61440}
    LASTLINE=${LASTLINE:-61440}
    EARLYH=${EARLYH:-0}
    ;;
  prudent)
    PWAIT=${PWAIT:-$PRUDENT_WAIT_CS}
    ;;
esac
FIFO=$D/.tick${K}_$$
rm -f $FIFO $STOPF
# WAITFD=1 once the pipe is open: every wait below is a read on it, which a stop request ends at
# once. If the pipe could not be made, the waits fall back to sleep, so the loop never spins.
WAITFD=0
mkfifo $FIFO && exec 4<> $FIFO && WAITFD=1

# KiB and centiseconds. LINE, LASTLINE and SETTLE can be given in the environment.
LINE=${LINE:-524288}
LASTLINE=${LASTLINE:-131072}
FLOORRAM=153600
FALLQ=16384
STEPWAIT=30
ROUNDMEM=100
SETTLE=${SETTLE:-150}
STALE=50
# With the free swap below CLOSE a reading every 0.1 s; below NEAR every 0.25 s; below FAR every
# 0.5 s, and the candidates' pids are kept up to date; above it a reading every 2 s and nothing
# else. The free swap is never above the margin, so this only ever reads sooner than a cadence set
# by the margin. Cost measured on the console: ~1 ms per reading, 1 % of one core at 0.1 s. At
# 500 MiB/s (the fastest fall measured near the edge with Swap 4G) a reading 0.25 s late costs
# 125 MiB of margin, and one 0.1 s late costs 50.
CLOSE=786432
NEAR=1048576
FAR=3145728
FINDGAP=500
AVADJ=250
AVAGE=${AVAGE:-3000}
AVMIN=20480
AVSCAN=100
BOTTOM=${BOTTOM:-}
# Rule E: with the free swap below the line, so that only free RAM holds the margin up, a fall at
# RAM speed (at least EARLYQ KiB per 0.1 s, scaled with the time since the reading before) that
# would take the margin below the line within EARLYH more readings at that rate starts step 1
# before the line is crossed: the bottom app (and the background newcomers) only, never the top
# app. Step 2 and the last line stay as they are; a step 1 started this way counts for ROUNDMEM like
# any other. EARLYH=0 turns it off. Tested on the PC (one and two readings ahead) and then on the
# console with two: it kept the game in the two hardest tests; in a false alarm it closed the
# bottom app though it was not needed. Two readings were chosen.
EARLYH=${EARLYH:-2}
# 65536 (640 MiB/s) instead of 131072, from the PC simulation: No Man's Sky's real
# launch (850-1050 MiB/s) set E2 off in 8 of 8 runs, the swap left at the order went from 147-181
# to 213-254 MiB, with no extra bottom-app closes in the 126 scenarios.
EARLYQ=${EARLYQ:-65536}
# Patient line ("prudent" mode, see the top of the file): off unless PWAIT > 0.
PLINE=${PLINE:-1048576}
PWAIT=${PWAIT:-0}
PGAME=${PGAME:-1}

# Candidates; a repeated package (an app on both screens) counts once. BIX is the bottom-screen
# one, or -1.
NP=0
if [ "$PLATFORM" = root ]; then
  NP=2
  PK[0]=-
  PK[1]=-
  UIDQ[0]=""
  UIDQ[1]=""
  set --
fi
for a in "$@"; do
  i=0
  while [ $i -lt $NP ] && [ "${PK[i]}" != "$a" ]; do i=$((i + 1)); done
  if [ $i = $NP ]; then
    PK[NP]=$a
    NP=$((NP + 1))
  fi
done
BIX=-1
i=0
while [ $i -lt $NP ]; do
  [ -n "$BOTTOM" ] && [ "${PK[i]}" = "$BOTTOM" ] && BIX=$i
  i=$((i + 1))
done
[ "$PLATFORM" = root ] && BIX=1

# uid -> package pairs (" uid:package ...", read once now, with no pressure) and the uids the
# background part of step 1 never touches: the candidates, the launcher, SystemUI, the keyboard
# and Thor Guard. The twin does not need them.
UMAP=" "
PROT=" "
LASTIME=""
if [ "$PLATFORM" = root ]; then
  while read -r a b rest; do
    case "$b" in ''|*[!0-9]*) continue ;; esac
    UMAP="$UMAP$b:$a "
  done 2>/dev/null < "$PKGLIST"
  read_screen
  load_protected "$SCR_IME"
  PROT=$PROTU
  LASTIME=$SCR_IME
elif [ $TWIN = 0 ]; then
  UMAP=" $(cmd package list packages -U 2>/dev/null | while read -r a b; do print -n "${b#uid:}:${a#package:} "; done)"
  IME=$(settings get secure default_input_method 2>/dev/null)
  IME=${IME%%/*}
  for pk in com.android.launcher3 com.android.systemui com.thorguard.app $IME "${PK[@]}"; do
    case "$UMAP" in
      *":$pk "*)
        t=${UMAP%%:$pk *}
        PROT="$PROT${t##* } "
        ;;
    esac
  done
fi

# Killer run inside each app's user (run-as), one per package: waits on its pipe for
# "kill <pid>" or "quit".
KILLER='KF=$1
PKG=$2
exec 3<> $KF
while [ -p $KF ]; do
  if read -t 2 -r -u3 c p; then
    case $c in
      kill)
        kill -9 $p
        read -r u x < /proc/uptime
        echo "$u killer $PKG pid=$p"
        ;;
      quit) exit ;;
    esac
  fi
done'

# The clock in one go (about 18 one-byte calls with the read builtin). A reading that does not look like a
# clock leaves the last one.
now() {
  _u=$(< /proc/uptime)
  _u=${_u%% *}
  case $_u in
    [0-9]*.[0-9]*) U=$_u; C=${U%.*}${U#*.} ;;
  esac
}

log() {
  now
  print "$U $*" >> $OUT
}

# /proc/meminfo in one go too (a few calls instead of about 1500 one-byte ones), split into
# words. The three values are found by name once; after that their word positions are kept and
# checked by name on every reading: MTOK words in all, MemAvailable: at word MP1, SwapTotal: MP2
# words further and SwapFree: MP3 after that (the kernel's order). Another number of words, a
# name not where it was or another order goes back to the search by name. Only whole numbers are
# taken; a failed or empty read leaves -1, as before. The shifts stay inside the words: the
# positions were found with this same number of words, with SwapFree: before the last word.
MTOK=""
MP1=""
MP2=""
MP3=""
mem() {
  MA=-1
  SF=-1
  ST=-1
  _m=$(< "$MEMINFO")
  set -f
  set -- $_m
  set +f
  if [ -n "$MP1" ] && [ "$#" = "$MTOK" ]; then
    shift $MP1
    if [ "$1" = MemAvailable: ]; then
      case $2 in ''|*[!0-9]*) ;; *) MA=$2 ;; esac
      shift $MP2
      if [ "$1" = SwapTotal: ]; then
        case $2 in ''|*[!0-9]*) ;; *) ST=$2 ;; esac
        shift $MP3
        if [ "$1" = SwapFree: ]; then
          case $2 in ''|*[!0-9]*) ;; *) SF=$2 ;; esac
          return
        fi
      fi
    fi
    MA=-1
    ST=-1
    set -f
    set -- $_m
    set +f
  fi
  MP1=""
  _n=$#
  _i=0
  _a=-1
  _b=-1
  _c=-1
  while [ $# -gt 1 ]; do
    case $1 in
      MemAvailable:) _a=$_i; case $2 in ''|*[!0-9]*) ;; *) MA=$2 ;; esac ;;
      SwapTotal:) _b=$_i; case $2 in ''|*[!0-9]*) ;; *) ST=$2 ;; esac ;;
      SwapFree:) _c=$_i; case $2 in ''|*[!0-9]*) ;; *) SF=$2 ;; esac ;;
    esac
    [ $_a -ge 0 ] && [ $_b -ge 0 ] && [ $_c -ge 0 ] && break
    shift
    _i=$((_i + 1))
  done
  if [ $_a -ge 0 ] && [ $_b -gt $_a ] && [ $_c -gt $_b ]; then
    MTOK=$_n
    MP1=$_a
    MP2=$((_b - _a))
    MP3=$((_c - _b))
  fi
}

# One killer per package, started now. The pipes stay open (no message is lost, nothing blocks)
# and each helper leaves when its pipe is removed.
i=0
[ "$PLATFORM" = root ] && i=$NP
while [ $i -lt $NP ]; do
  KF=$D/.kill${K}_${$}_$i
  rm -f $KF
  mkfifo $KF && chmod 666 $KF
  run-as ${PK[i]} sh -c "$KILLER" sh $KF ${PK[i]} >> $OUT 2>&1 &
  i=$((i + 1))
done

NAK=0
if [ $TWIN = 0 ] && [ "$PLATFORM" != root ]; then
  for a in ${AVKILLERS:-}; do
    KF=$D/.killa_${$}_$NAK
    rm -f $KF
    mkfifo $KF && chmod 666 $KF
    run-as $a sh -c "$KILLER" sh $KF $a >> $OUT 2>&1 &
    AKP[NAK]=$a
    NAK=$((NAK + 1))
  done
fi

tell() {
  exec 5<> $D/.kill${K}_${$}_$1
  print -u5 "$2"
  exec 5>&-
}

tell_a() {
  exec 5<> $D/.killa_${$}_$1
  print -u5 "$2"
  exec 5>&-
}

finish() {
  if [ "$PLATFORM" != root ]; then
    i=0
    while [ $i -lt $NP ]; do
      tell $i quit
      i=$((i + 1))
    done
    i=0
    while [ $i -lt $NAK ]; do
      tell_a $i quit
      i=$((i + 1))
    done
  fi
  log "lag_summary readings=$NREAD late_over_10cs=$LAGN max_late_cs=$LAGMAX"
  log "stop acts=$ACTS"
  exec 4<&-
  rm -f $FIFO $D/.kill${K}_${$}_* $D/.killa_${$}_* $STOPF
  if [ "$PLATFORM" = root ]; then
    rm -f "$PIDF"
    [ -d "$D" ] && print "stopped" > "$STATEF" 2>/dev/null
  fi
  exit 0
}

# Process start time in cs since boot (field 22 of /proc/<pid>/stat; Android counts 100 ticks
# per second) in SC, its state letter in SS and its flags (field 9) in SFL, or SC and SS empty.
start_cs() {
  SC=""
  SS=""
  SFL=0
  line=""
  read -r line 2>/dev/null < /proc/$1/stat
  [ -n "$line" ] || return
  line=${line##*\) }
  # Split without file name expansion: a process name can hold any character, so its words must
  # never turn into file names. Only whole numbers go on to the arithmetic.
  set -f
  set -A SA -- $line
  set +f
  SS=${SA[0]}
  SFL=${SA[6]:-0}
  SC=${SA[19]}
  case "$SFL" in *[!0-9]*) SFL=0 ;; esac
  case "$SC" in *[!0-9]*) SC="" ;; esac
}

# Pid of candidate $1 by name, with its start time.
find_pid() {
  fq=$1
  FPID[fq]=""
  if [ "$PLATFORM" = root ]; then
    [ -n "${UIDQ[fq]}" ] || return
    uid_pids ${UIDQ[fq]}
    for p in $PIDS; do
      start_cs $p
      if [ -n "$SC" ] && [ "$SS" != Z ] && [ "$SS" != X ]; then
        FPID[fq]=$p
        BORN[fq]=$SC
        return
      fi
    done
    return
  fi
  for d in /proc/[0-9]*; do
    c=""
    read -r c 2>/dev/null < $d/cmdline
    if [ "$c" = "${PK[fq]}" ]; then
      start_cs ${d#/proc/}
      if [ -n "$SC" ]; then
        FPID[fq]=${d#/proc/}
        BORN[fq]=$SC
      fi
      break
    fi
  done
}

# Candidate $1's process (pid $2) is gone: logged, with how long after this watchdog's own
# order when it had sent one. VANT = when an app that this watchdog had not ordered closed was
# last seen gone or being closed; its own orders already have their time in STEPT (counting
# again from the moment the app is seen gone made step 2 0.3 s late in the PC dry run s48).
gone() {
  if [ -n "${KT[$1]}" ]; then
    print "$U kill_confirmed ${PK[$1]} pid=$2 after_cs=$((C - KT[$1]))" >> $OUT
    [ "$PLATFORM" = root ] && print "$U closed ${PK[$1]} uid=${UIDQ[$1]} after_cs=$((C - KT[$1]))" >> $CLOSEDF
    KT[$1]=""
  else
    print "$U candidate_gone ${PK[$1]} pid=$2 (closed by someone else)" >> $OUT
    VANT=$C
  fi
}

# The candidates' pids, and ALIVE = how many are running. A known pid must still be the same
# process (start time) and not a zombie; one being closed (PF_EXITING) counts as running until
# it is gone, and sets VANT. A pid that cannot be read is gone only on the second reading in a
# row (one failed reading never changes anything, as with /proc/meminfo); a zombie or another
# process under that pid is gone at once. A missing one is looked up by name only above NEAR,
# at most every FINDGAP. Dry runs take each pid from its fake pid file (a killed dummy stays in
# /proc as a zombie until the replay's next line, so the state is checked there too). An order
# still unanswered after 2 s is logged once and may be sent again.
track() {
  ALIVE=0
  FOUND=0
  q=0
  while [ $q -lt $NP ]; do
    old=${FPID[q]}
    if [ "$PLATFORM" = root ]; then
      FPID[q]=""
      # With no order pending, the folder where this app's first process was found (FPDIR)
      # is read first, its first line only: a valid pid there means the app runs, as uid_pids
      # would say. Anything else (first sight, an order pending, that folder empty or gone) looks
      # through the whole uid as before and keeps the folder of the first pid it finds. Closing
      # goes by uid, so this pid only names the app in the journal.
      if [ -n "${FPDIR[q]}" ] && [ -n "${UIDQ[q]}" ] && [ -z "${KT[q]}" ]; then
        fp=""
        read -r fp 2>/dev/null < "${FPDIR[q]}/cgroup.procs"
        case "$fp" in ''|*[!0-9]*) ;; *) [ "$fp" -gt 1 ] && FPID[q]=$fp ;; esac
      fi
      if [ -z "${FPID[q]}" ] && [ -n "${UIDQ[q]}" ]; then
        FPDIR[q]=""
        uid_pids ${UIDQ[q]}
        if [ $NPIDS -gt 0 ]; then
          FPID[q]=${PIDS# }
          FPID[q]=${FPID[q]%% *}
          FPDIR[q]=$UPDIR
          if [ -n "${KT[q]}" ] && [ -z "${ESC[q]}" ] && [ $((C - KT[q])) -ge 10 ]; then
            ESC[q]=1
            for p in $PIDS; do
              case "$p" in ''|*[!0-9]*) continue ;; esac
              [ "$p" -gt 1 ] && kill -9 $p 2>/dev/null
            done
            print "$U close_escalated ${PK[q]} uid=${UIDQ[q]} pids=$NPIDS after_cs=$((C - KT[q]))" >> $OUT
          fi
        fi
      fi
      if [ -n "$old" ] && [ -z "${FPID[q]}" ]; then
        gone $q $old
        ESC[q]=""
      fi
      if [ -n "${FPID[q]}" ]; then
        ALIVE=$((ALIVE + 1))
        if [ -n "${KT[q]}" ] && [ $((C - KT[q])) -ge 200 ]; then
          print "$U kill_not_confirmed ${PK[q]} pid=${FPID[q]} after_s=2" >> $OUT
          KT[q]=""
          ESC[q]=""
        fi
      fi
      q=$((q + 1))
      continue
    fi
    if [ -n "$FAKEFP" ]; then
      pid=""
      read -r pid 2>/dev/null < $FAKEFP/${PK[q]}.pid
      st=miss
      if [ -n "$pid" ]; then
        start_cs $pid
        if [ "$SS" = Z ] || [ "$SS" = X ]; then
          st=dead
        elif [ -n "$SC" ]; then
          st=ok
          BORN[q]=$SC
        fi
      fi
    else
      pid=$old
      st=none
      if [ -n "$old" ]; then
        start_cs $old
        if [ -z "$SC" ]; then
          st=miss
        elif [ "$SC" != "${BORN[q]}" ] || [ "$SS" = Z ] || [ "$SS" = X ]; then
          st=dead
        else
          st=ok
          [ $((SFL & 4)) -ne 0 ] && [ -z "${KT[q]}" ] && VANT=$C
        fi
      fi
    fi
    case $st in
      ok)
        FPID[q]=$pid
        MISS[q]=0
        ;;
      dead)
        FPID[q]=""
        MISS[q]=0
        ;;
      miss)
        MISS[q]=$((${MISS[q]:-0} + 1))
        [ ${MISS[q]} -ge 2 ] && FPID[q]=""
        ;;
    esac
    if [ -z "$FAKEFP" ] && [ -z "${FPID[q]}" ] && [ -z "$old" ] && { [ "$PLATFORM" = root ] || { [ $SF -ge $NEAR ] && [ $((C - LASTFIND)) -ge $FINDGAP ]; }; }; then
      find_pid $q
      FOUND=1
    fi
    if [ -n "$old" ] && [ "${FPID[q]}" != "$old" ]; then gone $q $old; fi
    if [ -n "${FPID[q]}" ]; then
      ALIVE=$((ALIVE + 1))
      if [ -n "${KT[q]}" ] && [ $((C - KT[q])) -ge 200 ]; then
        print "$U kill_not_confirmed ${PK[q]} pid=${FPID[q]} after_s=2" >> $OUT
        KT[q]=""
      fi
    fi
    q=$((q + 1))
  done
  [ $FOUND = 1 ] && LASTFIND=$C
}

# Background processes that started in the last AVAGE cs, with oom_score_adj >= AVADJ, VmRSS >=
# AVMIN KiB and a uid outside PROT: AVN of them, pids/uids/adj/rss in AVP/AVU/AVA/AVR. Only
# /proc reads that never block (oom_score_adj, stat, status; never cmdline).
aval_scan() {
  AVN=0
  now
  for d in /proc/[0-9]*; do
    a=""
    read -r a 2>/dev/null < $d/oom_score_adj
    [ -n "$a" ] || continue
    [ $a -ge $AVADJ ] || continue
    start_cs ${d#/proc/}
    [ -n "$SC" ] || continue
    [ $((C - SC)) -le $AVAGE ] || continue
    u=""
    r=0
    { while read -r k v w; do case $k in Uid:) u=$v ;; VmRSS:) r=$v ;; esac; done < $d/status; } 2>/dev/null
    [ -n "$u" ] || continue
    case "$PROT" in *" $u "*) continue ;; esac
    [ "$PLATFORM" = root ] && [ "$u" = "${UIDQ[0]}" ] && continue
    [ $r -ge $AVMIN ] || continue
    AVP[AVN]=${d#/proc/}
    AVU[AVN]=$u
    AVA[AVN]=$a
    AVR[AVN]=$r
    AVN=$((AVN + 1))
  done
}

# Closes what aval_scan found: a pre-armed killer for the AVKILLERS packages, "am kill <package>"
# in the background (never waited for) for those at adj >= 500, once per package; the rest only
# logged (the real watchdog kills them as root).
aval_act() {
  done_pk=" "
  i=0
  while [ $i -lt $AVN ]; do
    u=${AVU[i]}
    pkg=""
    case "$UMAP" in
      *" $u:"*)
        pkg=${UMAP#* $u:}
        pkg=${pkg%% *}
        ;;
    esac
    j=0
    while [ $j -lt $NAK ] && [ "${AKP[j]}" != "$pkg" ]; do j=$((j + 1)); done
    if [ "$PLATFORM" = root ]; then
      kp=${AVP[i]}
      case "$kp" in ''|*[!0-9]*) kp=0 ;; esac
      if [ "$MODE" = close ] && [ "$kp" -gt 1 ] && ! protected_uid "$u"; then
        kill -9 $kp 2>/dev/null
        print "$U avalanche_kill_root pkg=${pkg:-uid$u} uid=$u pid=$kp adj=${AVA[i]} rss_kB=${AVR[i]}" >> $OUT
        print "$U close_background ${pkg:-uid$u} uid=$u pid=$kp rule=background mode=$WDMODE margin_kB=$FE swapfree_kB=$SF" >> $CLOSEDF
      else
        print "$U avalanche_would_kill pkg=${pkg:-uid$u} uid=$u pid=${AVP[i]} adj=${AVA[i]} rss_kB=${AVR[i]}" >> $OUT
      fi
    elif [ $j -lt $NAK ] && [ "$MODE" = close ] && [ -z "$FAKEFP" ]; then
      tell_a $j "kill ${AVP[i]}"
      print "$U avalanche_kill_test pkg=$pkg pid=${AVP[i]} adj=${AVA[i]} rss_kB=${AVR[i]} (pre-armed killer, as root would)" >> $OUT
    elif [ ${AVA[i]} -ge 500 ] && [ -n "$pkg" ] && [ "$MODE" = close ] && [ -z "$FAKEFP" ]; then
      case "$done_pk" in
        *" $pkg "*) ;;
        *)
          am kill $pkg > /dev/null 2>&1 &
          done_pk="$done_pk$pkg "
          ;;
      esac
      print "$U avalanche_kill pkg=$pkg pid=${AVP[i]} adj=${AVA[i]} rss_kB=${AVR[i]}" >> $OUT
    else
      print "$U avalanche_would_kill_root pkg=${pkg:-uid$u} pid=${AVP[i]} adj=${AVA[i]} rss_kB=${AVR[i]}" >> $OUT
    fi
    i=$((i + 1))
  done
}

# The background part of step 1, at most once every AVSCAN: BGFOUND=1 when this call found
# something to close. Not for the twin. Dry runs leave it out (it reads the real /proc), unless
# AVTEST is set.
background() {
  BGFOUND=0
  [ $TWIN = 0 ] || return
  if [ "$PLATFORM" = root ] && [ "$PROTOK" != 1 ]; then return; fi
  { [ -z "$FAKEFP" ] || [ -n "$AVTEST" ]; } || return
  now
  [ $C -ge $AVNEXT ] || return
  T0=$C
  aval_scan
  now
  AVNEXT=$((C + AVSCAN))
  if [ $AVN -gt 0 ]; then
    BGFOUND=1
    print "$U avalanche found=$AVN scan_cs=$((C - T0)) margin_kB=$FE" >> $OUT
    aval_act
  fi
}

# Sends the close orders: $1 = bottom (only the bottom-screen app) or all (every candidate
# still running); $2 = the rule's name for the log. Before each order the pid must still be the
# same process; one that already has an order less than 2 s old is not sent another. NK = how
# many orders went out. Nothing is waited for: track logs each app when it is gone. An app that
# is found gone right here sets VANT, like any app seen gone. STALEORD=1 when an order was held
# back because the reading had grown old (the caller then reads again).
close_apps() {
  NK=0
  q=0
  while [ $q -lt $NP ]; do
    kp=${FPID[q]}
    if [ -n "$kp" ] && [ -z "${KT[q]}" ] && { [ $1 = all ] || [ $q = $BIX ]; }; then
      cok=0
      if [ "$PLATFORM" = root ]; then
        uid_alive ${UIDQ[q]} && cok=1
      else
        start_cs $kp
        [ -n "$SC" ] && [ "$SC" = "${BORN[q]}" ] && [ "$SS" != Z ] && [ "$SS" != X ] && cok=1
      fi
      if [ $cok = 1 ]; then
        # Held up between the decision and this order (paused, or stuck on something)? Then the
        # decision rests on an old reading: no order now, the main loop reads again (once: a
        # watchdog that is always this slow must still act).
        now
        if [ $((C - CR)) -gt $STALE ] && [ $STALEO = 0 ]; then
          print "$U stale_order age_cs=$((C - CR)) ${PK[q]} pid=$kp (not sent, reading again)" >> $OUT
          STALEO=1
          STALEORD=1
          break
        fi
        STALEO=0
        CLOSED_BY=-
        if [ "$MODE" = close ]; then
          if [ "$PLATFORM" = root ]; then close_uid ${UIDQ[q]}; else tell $q "kill $kp"; fi
        fi
        now
        print "$HEAD culprit=${PK[q]} pid=$kp rule=$2" >> $OUT
        if [ "$PLATFORM" = root ]; then
          case $2 in
            patient_*) bl=$((C - ${PST:-$C})) ;;
            *) if [ -n "$BST" ]; then bl=$((C - BST)); else bl=-; fi ;;
          esac
          print "$U close ${PK[q]} uid=${UIDQ[q]} rule=$2 mode=$WDMODE margin_kB=$FE swapfree_kB=$SF below_cs=$bl by=$CLOSED_BY" >> $CLOSEDF
          notice_add $q $2
        fi
        if [ "$MODE" = close ]; then
          print "$U kill_sent ${PK[q]} pid=$kp" >> $OUT
          KT[q]=$C
        fi
        KILLT=$C
        RECT=$C
        NK=$((NK + 1))
      else
        # Running at the last reading and gone now: someone else has just closed it.
        now
        VANT=$C
      fi
    fi
    q=$((q + 1))
  done
  [ $NK -gt 0 ] && ACTS=$((ACTS + 1))
}

# Rule 4: the round is over. With an order sent, SETTLE before the next one; with nobody left
# to close, a line in the log every 5 s.
round_done() {
  S1=0
  now
  if [ $NK -gt 0 ]; then
    if [ "$MODE" = close ]; then COOL=$((KILLT + SETTLE)); else COOL=$((C + 500)); fi
  elif [ $ALIVE = 0 ] && [ $((C - LASTNONE)) -ge 500 ]; then
    print "$HEAD culprit=none (no candidate app is running)" >> $OUT
    LASTNONE=$C
  fi
}

log "start version=1.1 platform=$PLATFORM wd_mode=$WDMODE patient_line_kB=$PLINE patient_wait_cs=$PWAIT patient_game=$PGAME early_h=$EARLYH early_q_kB=$EARLYQ twin=$TWIN mode=$MODE packages=${PK[*]} bottom=${BOTTOM:-none} line_kB=$LINE last_line_kB=$LASTLINE floor_ram_kB=$FLOORRAM falling_kB=$FALLQ step_wait_cs=$STEPWAIT round_mem_cs=$ROUNDMEM settle_cs=$SETTLE stale_cs=$STALE close_kB=$CLOSE near_kB=$NEAR far_kB=$FAR av_adj=$AVADJ av_age_cs=$AVAGE protected_uids=${PROT# } av_killers=${AVKILLERS:-none}"
PREP=0
BST=""
LOWFE=0
LOWSF=0
LOWC=0
BELOW=0
PFE=-1
ALIVE=0
S1=0
S1T=0
STEPT=0
VANT=0
NK=0
BGFOUND=0
AVNEXT=0
AVN=0
STALEN=0
STALEO=0
STALEORD=0
COOL=0
PST=""
PSTAGE=0
PKT=0
KILLT=0
RECT=0
ACTS=0
LASTNONE=0
LATE=0
NREAD=0
LAGN=0
LAGMAX=0
WREAD=0
WLAGN=0
WMAX=0
LASTLAG=0
LASTSTAT=0
LASTBAD=0
LASTST=-1
PREV=0
TICK=200
# The candidates' pids, once, before anything else (later lookups only above 1 GiB).
now
LASTFIND=$((C - FINDGAP))
LASTTRIM=$C
if [ "$PLATFORM" = root ]; then
  if protect_self; then log "oom_score_adj=-1000"; else log "oom_score_adj_not_set value=${OOMADJ:-?}"; fi
  log "memory_total_kB=$MEMT swap_total_kB=$SWAPT protected_found=$PROTN protected_ok=$PROTOK"
  # Without the essential protected uids (packages.list unreadable or incomplete) the watchdog
  # cannot tell the launcher, the keyboard or Thor Guard apart in the background: no background
  # closes then (the screens' apps are still checked by name).
  [ "$PROTOK" = 1 ] || log "protected_list_incomplete found=$PROTN (no background closes)"
fi
EPK=" "
ERULE=""
ELOWF=""
ELOWS=""
EBL=-
EPEND=0

# Root: a close order joins the notice of this episode (never the background ones).
notice_add() {
  case "$EPK" in *" ${PK[$1]} "*) ;; *) EPK="$EPK${PK[$1]} " ;; esac
  [ -n "$ERULE" ] || ERULE=$2
  if [ -z "$ELOWF" ] || [ $FE -lt $ELOWF ]; then ELOWF=$FE; fi
  if [ -z "$ELOWS" ] || [ $SF -lt $ELOWS ]; then ELOWS=$SF; fi
  case $2 in patient_*) EBL=$((C - ${PST:-$C})) ;; esac
  EPEND=1
}

# Root: on every reading while a notice is pending, the lowest margin and free swap so far; the
# notice is written once the episode is over (above the line and every order answered), so the
# app shows the real lowest values ("0 MB" when the free swap reached 0).
notice_check() {
  [ $EPEND = 1 ] || return
  if [ $FE -lt $ELOWF ]; then ELOWF=$FE; fi
  if [ $SF -lt $ELOWS ]; then ELOWS=$SF; fi
  [ -z "$BST" ] || return
  [ -z "${KT[0]}" ] && [ -z "${KT[1]}" ] || return
  pl=${EPK# }
  pl=${pl% }
  print "$U notice ${pl// /,} rule=$ERULE mode=$WDMODE low_margin_kB=$ELOWF low_swap_kB=$ELOWS below_cs=$EBL" >> $CLOSEDF
  EPK=" "
  ERULE=""
  ELOWF=""
  ELOWS=""
  EBL=-
  EPEND=0
}

# Root: slot $1 (0 = top, 1 = bottom) shows package $2 with uid $3. A protected app, the launcher
# or nothing leaves the slot empty ("-"); an app on both screens counts once, as the top one.
set_slot() {
  sp=$2
  su=$3
  if [ "$sp" = - ] || protected_uid "$su" || protected_package "$sp" "$SCR_IME"; then
    sp=-
    su=""
  fi
  if [ "$1" = 1 ] && [ "$sp" != - ] && { [ "$sp" = "${PK[0]}" ] || [ "$su" = "${UIDQ[0]}" ]; }; then
    sp=-
    su=""
  fi
  [ "$sp" = "${PK[$1]}" ] && return
  PK[$1]=$sp
  UIDQ[$1]=$su
  FPID[$1]=""
  FPDIR[$1]=""
  BORN[$1]=""
  KT[$1]=""
  MISS[$1]=0
  print "$U screen slot=$1 package=$sp uid=${su:--}" >> $OUT
}

# Root: the package of uid $1 into PKOF (from packages.list as read at the start), or "uid<n>".
pkg_of() {
  PKOF=uid$1
  case "$UMAP" in
    *" $1:"*)
      PKOF=${UMAP#* $1:}
      PKOF=${PKOF%% *}
      ;;
  esac
}

# Root: what is on each screen, from screen.txt, on every reading (two small files, builtins only).
# When the tracker's heartbeat is more than 2 s old (stuck asking Android, dead, never started),
# the list may be old: then, while the memory is getting tight (PREP), at most once a second, the
# apps on screen come from /proc instead (visible_scan, visible_pick). Without this a missing list
# would leave nothing to close.
LISTST=""
FBNEXT=0
SCR_FORCE=0
screen_refresh() {
  read_screen $C
  if screen_stale $C; then
    # Without the essential protected uids the fallback could take the launcher or Thor Guard for
    # an app (visible too, with no name to check): then it fills nothing, and the screens stay
    # empty until the list is back. Nothing is closed rather than the wrong thing.
    if [ "$PROTOK" != 1 ]; then
      if [ "$LISTST" != stale_noprot ]; then
        LISTST=stale_noprot
        print "$U screen_list_stale beat_cs=$SCR_BEAT fallback=off (protected list incomplete)" >> $OUT
      fi
      set_slot 0 - ""
      set_slot 1 - ""
      return
    fi
    if [ "$LISTST" != stale ]; then
      LISTST=stale
      print "$U screen_list_stale beat_cs=$SCR_BEAT" >> $OUT
    fi
    if [ $PREP = 1 ] && [ $C -ge $FBNEXT ]; then
      FBNEXT=$((C + 100))
      visible_scan
      visible_pick "${UIDQ[0]}"
      if [ -n "$FB_TOP" ]; then pkg_of $FB_TOP; set_slot 0 "$PKOF" "$FB_TOP"; else set_slot 0 - ""; fi
      if [ -n "$FB_BOT" ]; then pkg_of $FB_BOT; set_slot 1 "$PKOF" "$FB_BOT"; else set_slot 1 - ""; fi
    fi
    return
  fi
  if [ "$LISTST" != alive ]; then
    LISTST=alive
    print "$U screen_list_alive" >> $OUT
    SCR_CHANGED=1
  fi
  # The slots are set again only when something set_slot depends on may have changed: a new
  # list, the list back after being stale (the fallback may have set the slots), or the reading
  # after the protected list was loaded again for a new keyboard (set_slot checks uids against
  # it). In between, set_slot with the same list would change nothing.
  if [ "$SCR_CHANGED" = 1 ] || [ "$SCR_FORCE" = 1 ]; then
    SCR_FORCE=0
    set_slot 0 "$SCR_TOP" "$SCR_TOPU"
    set_slot 1 "$SCR_BOT" "$SCR_BOTU"
    if [ "$SCR_IME" != "$LASTIME" ]; then
      load_protected "$SCR_IME"
      PROT=$PROTU
      LASTIME=$SCR_IME
      SCR_FORCE=1
    fi
  fi
}
FE=$FAR
SF=$FAR
track
while [ ! -f $STOPF ] && { [ "$PLATFORM" != root ] || [ -f "$D/watchdog.sh" ]; }; do
  mem
  now
  CR=$C
  # A failed reading never counts as low memory.
  if [ $MA -lt 0 ] || [ $SF -lt 0 ] || [ $ST -lt 0 ]; then
    if [ $((C - LASTBAD)) -ge 500 ]; then
      print "$U bad_read MemAvailable=$MA SwapFree=$SF SwapTotal=$ST (skipped)" >> $OUT
      LASTBAD=$C
    fi
    PREV=$C
    TICK=50
    read -t 0.5 -u4 _x 2>/dev/null || [ $WAITFD = 1 ] || sleep 0.5
    continue
  fi
  # Swap 4G turned on or off: the margin jumps by 4 GiB without anything being consumed.
  if [ $LASTST -ge 0 ] && { [ $((ST - LASTST)) -gt 65536 ] || [ $((LASTST - ST)) -gt 65536 ]; }; then
    print "$U swap_total_changed from_kB=$LASTST to_kB=$ST (state reset)" >> $OUT
    BST=""
    BELOW=0
    S1=0
    PFE=-1
  fi
  LASTST=$ST
  # How late this reading came (the wait asked for was TICK cs): a stall is logged at once, the
  # rest is summed in the "lag" lines.
  LATE=0
  DT=0
  if [ $PREV -gt 0 ]; then
    LATE=$((C - PREV - TICK))
    DT=$((C - PREV))
    NREAD=$((NREAD + 1))
    WREAD=$((WREAD + 1))
    [ $LATE -gt $LAGMAX ] && LAGMAX=$LATE
    [ $LATE -gt $WMAX ] && WMAX=$LATE
    if [ $LATE -gt 10 ]; then
      LAGN=$((LAGN + 1))
      WLAGN=$((WLAGN + 1))
    fi
    [ $LATE -gt 250 ] && print "$U stall gap_cs=$((C - PREV))" >> $OUT
  fi
  PREV=$C
  FE=$SF
  [ $MA -gt $FLOORRAM ] && FE=$((SF + MA - FLOORRAM))
  P0=$PREP
  if [ $SF -lt $FAR ]; then PREP=1; else PREP=0; fi
  if [ $PREP != $P0 ]; then
    if [ $PREP = 1 ]; then STN=preparation; else STN=rest; fi
    print "$U state=$STN margin_kB=$FE SwapFree=$SF MemAvailable=$MA" >> $OUT
  fi
  [ "$PLATFORM" = root ] && screen_refresh
  [ $PREP = 1 ] && track
  DQ=0
  [ $PFE -ge 0 ] && DQ=$((PFE - FE))
  PFE=$FE
  # Patient line (PC copy): PST = when the margin went below PLINE in this run of readings. A gap of
  # more than 2 s between readings (sleep: /proc/uptime keeps counting; a stall) starts it again.
  if [ $PWAIT -gt 0 ] && [ $TWIN = 0 ]; then
    if [ $FE -lt $PLINE ]; then
      if [ -z "$PST" ] || [ $DT -gt 200 ]; then
        PST=$C
        PSTAGE=0
      fi
    else
      PST=""
      PSTAGE=0
    fi
  fi
  if [ $FE -lt $LINE ]; then
    if [ -z "$BST" ]; then
      BST=$C
      LOWFE=$FE
      LOWSF=$SF
      LOWC=$C
      # A step 1 less than ROUNDMEM ago still counts (STEPT keeps its time).
      if [ $((C - S1T)) -lt $ROUNDMEM ]; then S1=1; else S1=0; fi
      print "$U line_below margin_kB=$FE SwapFree=$SF MemAvailable=$MA fall_kB=$DQ running=$ALIVE" >> $OUT
    else
      if [ $FE -lt $LOWFE ]; then
        LOWFE=$FE
        LOWC=$C
      fi
      if [ $SF -lt $LOWSF ]; then LOWSF=$SF; fi
    fi
    BELOW=$((BELOW + 1))
  else
    if [ -n "$BST" ]; then
      # Log only: the lowest margin and the lowest free swap of the readings under the line, and
      # when the lowest margin came. After an order the rules wait (5 s in dry mode), so
      # without this the log cannot tell how deep the margin went (seen in real use).
      print "$U line_low margin_kB=$LOWFE SwapFree=$LOWSF at_cs=$((LOWC - BST))" >> $OUT
      if [ "$PLATFORM" = root ] && [ $EPEND = 1 ]; then
        if [ $LOWFE -lt $ELOWF ]; then ELOWF=$LOWFE; fi
        if [ $LOWSF -lt $ELOWS ]; then ELOWS=$LOWSF; fi
      fi
      print "$U line_above margin_kB=$FE after_cs=$((C - BST))" >> $OUT
    fi
    BST=""
    BELOW=0
    S1=0
  fi
  if [ "$PLATFORM" = root ]; then
    notice_check
    if [ $((C - LASTSTAT)) -ge 500 ]; then
      if [ "$PROTOK" = 1 ]; then pst=ok; else pst=incomplete; fi
      print "running $$ mode=$WDMODE margin_kB=$FE swapfree_kB=$SF oom=$OOMADJ protect=$pst list=${LISTST:-none} time=$U" > $STATEF
      LASTSTAT=$C
    fi
    if [ $PREP = 0 ] && [ $((C - LASTTRIM)) -ge 180000 ]; then
      tail -n 400 "$OUT" > "$OUT.tmp" 2>/dev/null && mv -f "$OUT.tmp" "$OUT"
      LASTTRIM=$C
    fi
  elif [ $PREP = 1 ] && [ $((C - LASTSTAT)) -ge 500 ]; then
    print "$U status margin_kB=$FE SwapFree=$SF MemAvailable=$MA running=$ALIVE" >> $OUT
    LASTSTAT=$C
  fi
  if [ $PREP = 1 ] && [ $((C - LASTLAG)) -ge 6000 ]; then
    [ $LASTLAG -gt 0 ] && { [ "$PLATFORM" != root ] || [ $WLAGN -gt 0 ]; } && print "$U lag last60s readings=$WREAD late_over_10cs=$WLAGN max_late_cs=$WMAX" >> $OUT
    WREAD=0
    WLAGN=0
    WMAX=0
    LASTLAG=$C
  fi
  if [ $RECT -gt 0 ] && [ $MA -ge 1048576 ]; then
    print "$U recovered_1GiB after_cs=$((C - RECT)) SwapFree=$SF MemAvailable=$MA" >> $OUT
    RECT=0
  fi

  # Which rule is due: 3 (the last line), 1 (step 1) or 2 (step 2). Rule 4 is COOL.
  ACT=""
  if [ -n "$BST" ] && [ $C -ge $COOL ]; then
    if [ $FE -lt $LASTLINE ]; then
      ACT=lastline
    elif [ $S1 = 0 ]; then
      if [ $BELOW -ge 2 ] || [ $DQ -ge $FALLQ ]; then ACT=step1; fi
    elif [ $((C - STEPT)) -ge $STEPWAIT ] && [ $((C - VANT)) -ge $STEPWAIT ] && [ $DQ -ge 0 ]; then
      ACT=step2
    fi
  elif [ $EARLYH -gt 0 ] && [ -z "$BST" ] && [ $C -ge $COOL ] && [ $SF -lt $LINE ] && [ $DT -gt 0 ] && [ $DQ -gt 0 ] && [ $BIX -ge 0 ] && [ $((C - S1T)) -ge $ROUNDMEM ]; then
    ER=$((DQ * 10 / DT))
    if [ $ER -ge $EARLYQ ] && [ $((FE - EARLYH * ER)) -lt $LINE ] && [ -n "${FPID[BIX]}" ] && [ -z "${KT[BIX]}" ]; then
      ACT=early
      print "$U early_projection margin_kB=$FE SwapFree=$SF MemAvailable=$MA fall_kB=$DQ dt_cs=$DT rate_kB_per_10cs=$ER readings_ahead=$EARLYH" >> $OUT
    fi
  fi
  # Patient line (PC copy): only when no other rule is due, above the 512 line and outside COOL.
  if [ -z "$ACT" ] && [ $PWAIT -gt 0 ] && [ $TWIN = 0 ] && [ -n "$PST" ] && [ -z "$BST" ] && [ $C -ge $COOL ]; then
    if [ $PSTAGE = 0 ] && [ $((C - PST)) -ge $PWAIT ]; then
      ACT=patient1
    elif [ $PSTAGE = 1 ] && [ $((C - PKT)) -ge $PWAIT ]; then
      ACT=patient2
    fi
  fi
  # Held up since the reading (paused, or stuck on something)? Then it is old: read again, once
  # (a watchdog that is always this slow must still act).
  if [ -n "$ACT" ]; then
    now
    if [ $((C - CR)) -gt $STALE ] && [ $STALEN = 0 ]; then
      print "$U stale_reading age_cs=$((C - CR)) margin_kB=$FE (not acted on)" >> $OUT
      STALEN=1
      PREV=0
      PFE=-1
      continue
    fi
    STALEN=0
  fi
  if [ -n "$ACT" ]; then
    # Time under the line; "-" for rule E, which acts before the line is crossed.
    if [ -n "$BST" ]; then BCS=$((C - BST)); else BCS=-; fi
    if [ $TWIN = 1 ]; then
      HEAD="$U act why=$ACT margin_kB=$FE SwapFree=$SF MemAvailable=$MA fall_kB=$DQ below_cs=$BCS late_cs=$LATE"
    else
      HEAD="$U trigger=$ACT margin_kB=$FE SwapFree=$SF MemAvailable=$MA fall_kB=$DQ armed_cs=$BCS late_cs=$LATE"
    fi
    STALEORD=0
    case $ACT in
      step1)
        close_apps bottom step1_bottom
        if [ $STALEORD = 1 ]; then PREV=0; PFE=-1; continue; fi
        n1=$NK
        background
        S1=1
        now
        if [ $n1 -gt 0 ]; then
          STEPT=$KILLT
          S1T=$STEPT
        elif [ $BGFOUND = 1 ]; then
          STEPT=$C
          S1T=$STEPT
        elif [ $TWIN = 1 ] || [ $((C - VANT)) -lt $STEPWAIT ]; then
          # Nothing of its own to close, but the other watchdog may be at its step 1 (the twin
          # cannot see the background), or an app has just been seen gone.
          STEPT=$BST
        else
          # Nothing to close before the top app: step 2 at once.
          close_apps all step2_nothing_before
          if [ $STALEORD = 1 ]; then PREV=0; PFE=-1; continue; fi
          round_done
        fi
        ;;
      early)
        # Step 1 before the line: the bottom app and the background newcomers, never the top app;
        # with nothing to close, nothing happens (no step 2 from here).
        close_apps bottom early_bottom
        if [ $STALEORD = 1 ]; then PREV=0; PFE=-1; continue; fi
        n1=$NK
        background
        now
        if [ $n1 -gt 0 ]; then
          STEPT=$KILLT
          S1T=$STEPT
        elif [ $BGFOUND = 1 ]; then
          STEPT=$C
          S1T=$STEPT
        fi
        ;;
      step2)
        close_apps all step2
        if [ $STALEORD = 1 ]; then PREV=0; PFE=-1; continue; fi
        round_done
        ;;
      lastline)
        close_apps all lastline_all
        if [ $STALEORD = 1 ]; then PREV=0; PFE=-1; continue; fi
        background
        round_done
        ;;
      patient1)
        # Like rule E's step 1: the bottom app and the background newcomers, never the top app.
        # A step 1 sent this way counts for ROUNDMEM: if the margin crosses the 512 line within
        # ROUNDMEM, the 512 rules go to step 2 after STEPWAIT (and only if it is still falling),
        # instead of closing the top app at once for want of a bottom app. No COOL.
        close_apps bottom patient_bottom
        if [ $STALEORD = 1 ]; then PREV=0; PFE=-1; continue; fi
        n1=$NK
        background
        now
        if [ $n1 -gt 0 ]; then
          STEPT=$KILLT
          S1T=$STEPT
        elif [ $BGFOUND = 1 ]; then
          STEPT=$C
          S1T=$STEPT
        fi
        print "$U patient step=1 below_cs=$((C - PST)) margin_kB=$FE SwapFree=$SF MemAvailable=$MA sent=$n1" >> $OUT
        PSTAGE=1
        PKT=$C
        ;;
      patient2)
        # Still below PLINE PWAIT cs after patient step 1: with PGAME=1 every app still on screen
        # (the game too); with PGAME=0 nothing (the 512 rules stay as the net). No COOL.
        n2=0
        if [ $PGAME = 1 ]; then
          close_apps all patient_all
          if [ $STALEORD = 1 ]; then PREV=0; PFE=-1; continue; fi
          n2=$NK
        fi
        print "$U patient step=2 below_cs=$((C - PST)) margin_kB=$FE SwapFree=$SF MemAvailable=$MA sent=$n2 game_allowed=$PGAME" >> $OUT
        PSTAGE=2
        ;;
    esac
  fi

  if [ $PREP = 1 ]; then
    if [ $SF -lt $CLOSE ]; then
      TICK=10
      read -t 0.1 -u4 _x 2>/dev/null || [ $WAITFD = 1 ] || sleep 0.1
    elif [ $SF -lt $NEAR ]; then
      TICK=25
      read -t 0.25 -u4 _x 2>/dev/null || [ $WAITFD = 1 ] || sleep 0.25
    else
      TICK=50
      read -t 0.5 -u4 _x 2>/dev/null || [ $WAITFD = 1 ] || sleep 0.5
    fi
  else
    TICK=200
    read -t 2 -u4 _x 2>/dev/null || [ $WAITFD = 1 ] || sleep 2
  fi
done
finish
