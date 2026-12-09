#!/system/bin/sh
# underclock_on.sh [check] - turns the underclock on with the level saved in uc.level.
# It sets the speed cap of each core group and leaves the file read-only.
# With "check" it writes nothing to the system: it only says what it would do, in
# /data/local/tmp/thorguard_uc.txt.
DIR=$(cd "$(dirname "$0")" 2>/dev/null && pwd)
[ -n "$DIR" ] || exit 1
. "$DIR/common.sh"

CHECK_ONLY=0
[ "$1" = "check" ] && CHECK_ONLY=1
REPORT=/data/local/tmp/thorguard_uc.txt
uc_expire

# 1. Check before touching anything. PROBLEM is a reason code that the app turns into text.
PROBLEM=""
REASON=$(supported underclock)
if [ "$REASON" != "ok" ]; then
  PROBLEM="unsupported $REASON"
elif ! uc_read_level; then
  PROBLEM="unknown_level"
fi
if [ -z "$PROBLEM" ]; then
  set -- $UC_WANT
  for g in $UC_GROUPS; do
    F=$(uc_file "$g")
    CAP=$1
    shift
    case "$CAP" in
      "" | *[!0-9]*) PROBLEM="bad_cap $g" ;;
    esac
    if [ -z "$PROBLEM" ] && [ ! -f "$F" ]; then
      PROBLEM="missing_file $g"
    fi
    if [ -z "$PROBLEM" ]; then
      # It has to be a real step of the table and not go below the minimum AYN uses.
      case " $(uc_steps "$g") " in
        *" $CAP "*) ;;
        *) PROBLEM="cap_not_allowed $g $CAP" ;;
      esac
    fi
    if [ -z "$PROBLEM" ] && [ ! -f "$UC_MODES" ] && uc_locked "$F"; then
      # Another app already holds the cap locked. It is not taken away from it.
      PROBLEM="busy"
    fi
    [ -z "$PROBLEM" ] || break
  done
fi

if [ "$CHECK_ONLY" = 1 ]; then
  {
    echo "# $(date '+%Y-%m-%d %H:%M:%S') check level=$UC_LEVEL id=$(id -u)"
    echo "requested caps: $UC_WANT"
    for g in $UC_GROUPS; do
      F=$(uc_file "$g")
      echo "policy$g: cap=$(cat "$F" 2>&1) permissions=$(stat -c %a "$F" 2>&1) minimum=$(cat "$UC_CPUFREQ/policy$g/scaling_min_freq" 2>&1) allowed=$(uc_steps "$g")"
    done
    if [ -f "$UC_MODES" ]; then
      echo "own record: $(tr '\n' ';' < "$UC_MODES")"
    else
      echo "own record: none"
    fi
    echo "request: $(cat "$UC_STATE" 2>/dev/null)"
    if [ -z "$PROBLEM" ]; then
      echo "result: it can be turned on"
    else
      echo "result: it would NOT turn on ($PROBLEM)"
    fi
  } > "$REPORT.tmp" 2>&1
  mv -f "$REPORT.tmp" "$REPORT"
  chmod 644 "$REPORT"
  exit 0
fi

if [ -n "$PROBLEM" ]; then
  if [ "$PROBLEM" = "busy" ]; then
    echo "busy" > "$UC_STATE"
  else
    # The reason goes apart. If a cap of ours was already set, it stays set and keeps counting.
    echo "$PROBLEM" > "$DIR/uc.error"
    [ -f "$UC_MODES" ] || echo "off" > "$UC_STATE"
  fi
  uc_note "not turned on: $PROBLEM"
  sh "$DIR/status.sh"
  exit 3
fi

# 2. Save the original permissions before changing anything.
if [ ! -f "$UC_MODES" ]; then
  {
    echo "boot $(cat /proc/sys/kernel/random/boot_id 2>/dev/null)"
    for g in $UC_GROUPS; do
      echo "$g $(stat -c %a "$(uc_file "$g")")"
    done
  } > "$UC_MODES.tmp" && mv -f "$UC_MODES.tmp" "$UC_MODES"
fi

# 3. Write each cap and lock its file.
OK=1
set -- $UC_WANT
for g in $UC_GROUPS; do
  F=$(uc_file "$g")
  CAP=$1
  shift
  M=$(awk -v g="$g" '$1 == g { print $2 }' "$UC_MODES" 2>/dev/null)
  [ -n "$M" ] && chmod "$M" "$F"
  echo "$CAP" > "$F"
  # Read-only for everyone: that way AYN's service cannot raise the cap again.
  chmod 444 "$F"
  if [ "$(cat "$F")" != "$CAP" ] || ! uc_locked "$F"; then
    OK=0
  fi
done

if [ "$OK" = 1 ]; then
  echo "active $UC_LEVEL $UC_WANT" > "$UC_STATE"
  rm -f "$DIR/uc.error"
  uc_note "on level=$UC_LEVEL caps=$UC_WANT"
  sentinel_start
  sh "$DIR/status.sh"
else
  uc_note "level=$UC_LEVEL did not stay applied: undoing it"
  sh "$DIR/underclock_off.sh"
  echo "cap_not_applied" > "$DIR/uc.error"
  sh "$DIR/status.sh"
  exit 4
fi
