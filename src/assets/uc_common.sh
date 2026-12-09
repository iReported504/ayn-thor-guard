# uc_common.sh - parts of the underclock. It does not run by itself: common.sh sources it.
#
# The underclock writes the speed cap of each core group (scaling_max_freq) and leaves that file
# read-only, so AYN's service cannot raise the cap again. It only touches the maximums. It does not
# touch the minimums, the GPU or the governors.
UC_CPUFREQ=/sys/devices/system/cpu/cpufreq
UC_GROUPS="0 3 7"               # policy0 = cores 0-2, policy3 = cores 3-6, policy7 = core 7
UC_TOTAL=3
UC_STATE="$DIR/uc.state"        # what was requested: "active LEVEL C0 C3 C7", "off" or "busy"
UC_MODES="$DIR/uc.modes"        # permissions the files had before they were locked. If it exists, the caps are ours.
UC_LOG="$DIR/uc.log"

# The lowest value allowed as a cap for each group, in kHz and in the order of UC_GROUPS. They are
# the minimums AYN itself uses in its lowest performance mode. Below that the console would run
# slower than AYN ever lets it. No level and no manual setting goes below this.
UC_FLOORS="902400 1651200 1843200"

# Thor Guard's levels, in kHz and in the order of UC_GROUPS.
#   deep      the one that measured best on this console (Left 4 Dead at 60 FPS, 7 December 2026):
#             small cores at the speed the system leaves them at when idle (1459200), medium ones
#             at 1785600 and the prime one at AYN's minimum (1843200). With the medium cores at
#             1920000 the CPU ran about 3 degrees hotter at the same FPS; with 1651200 nothing
#             measurable was gained.
#   moderate  halfway between deep and the highest step of each table (2016000, 2707200 and
#             2956800), rounded down to a real step
#   relaxed   three quarters of that way, rounded down to a real step
# In the same measurement moderate ran about 7 degrees hotter than deep and relaxed about 14, at
# the same FPS: they are for games that need more processor.
UC_LEVELS="deep moderate relaxed"
uc_caps() {
  case "$1" in
    deep)     echo "1459200 1785600 1843200" ;;
    moderate) echo "1670400 2188800 2342400" ;;
    relaxed)  echo "1785600 2457600 2592000" ;;
    *) return 1 ;;
  esac
}

uc_file() {
  echo "$UC_CPUFREQ/policy$1/scaling_max_freq"
}

# uc_floor GROUP: the lowest cap allowed for that group.
uc_floor() {
  set -- $1 $UC_FLOORS
  case "$1" in
    0) echo "$2" ;;
    3) echo "$3" ;;
    7) echo "$4" ;;
  esac
}

# uc_steps GROUP: the steps of that group's table that are valid as a cap (from the floor up).
uc_steps() {
  tr ' ' '\n' < "$UC_CPUFREQ/policy$1/scaling_available_frequencies" 2>/dev/null \
    | awk -v s="$(uc_floor "$1")" '$1 ~ /^[0-9]+$/ && $1 + 0 >= s + 0 { printf "%s%s", (n++ ? " " : ""), $1 }'
}

# uc_data: what the screen needs to know about the underclock. It goes into supported.txt.
uc_data() {
  for _g in $UC_GROUPS; do
    echo "uc_steps$_g=$(uc_steps "$_g")"
  done
  for _n in $UC_LEVELS; do
    echo "uc_level_$_n=$(uc_caps "$_n")"
  done
}

# uc_read_level: reads uc.level and leaves the name in UC_LEVEL and the three caps in UC_WANT.
# The manual level comes as "manual C0 C3 C7". Returns 1 if it cannot be understood.
uc_read_level() {
  set -- $(tr -d '\r' < "$DIR/uc.level" 2>/dev/null)
  UC_LEVEL=${1:-deep}
  UC_WANT=""
  if [ "$UC_LEVEL" = "manual" ]; then
    [ $# -eq 4 ] || return 1
    UC_WANT="$2 $3 $4"
  else
    UC_WANT=$(uc_caps "$UC_LEVEL") || return 1
  fi
}

# uc_locked FILE: true if the file has no write permission at all.
uc_locked() {
  case "$(stat -c %a "$1" 2>/dev/null)" in
    "" | *[2367]*) return 1 ;;
    *) return 0 ;;
  esac
}

# The permissions in /sys go back to stock on a reboot: a record from another boot is no longer valid.
uc_expire() {
  [ -f "$UC_MODES" ] || return 0
  _a=$(cat /proc/sys/kernel/random/boot_id 2>/dev/null)
  grep -q "^boot $_a\$" "$UC_MODES" 2>/dev/null || rm -f "$UC_MODES"
}

# uc_release "TEXT OF uc.modes": gives each file its permissions and its stock cap back.
# It takes the text, not the file, so the sentinel can use it when the folder is already gone.
uc_release() {
  for _g in $UC_GROUPS; do
    _f=$(uc_file "$_g")
    _m=$(echo "$1" | awk -v g="$_g" '$1 == g { print $2 }')
    [ -n "$_m" ] && chmod "$_m" "$_f"
    cat "$UC_CPUFREQ/policy$_g/cpuinfo_max_freq" > "$_f" 2>/dev/null
  done
}

uc_note() {
  echo "$(date '+%Y-%m-%d %H:%M:%S') $*" >> "$UC_LOG"
  # The log does not grow without end.
  _n=$(wc -l < "$UC_LOG" 2>/dev/null)
  if [ "${_n:-0}" -gt 200 ]; then
    tail -n 100 "$UC_LOG" > "$UC_LOG.tmp" && mv -f "$UC_LOG.tmp" "$UC_LOG"
  fi
}

# uc_look: leaves in UC_SUMMARY how the underclock is right now.
#   "active LEVEL"  the caps are ours, they are locked and hold the requested values
#   "loose"         they are ours, but the system unlocked a file or restored the cap
#   "foreign"       they are ours in the record, but another app locked them with other values
#   "busy"          they are not ours and another app holds them locked
#   "off"           nobody limits the CPU
uc_look() {
  uc_expire
  UC_NOW=""
  UC_LOCKED=0
  for _g in $UC_GROUPS; do
    _f=$(uc_file "$_g")
    UC_NOW="$UC_NOW $(cat "$_f" 2>/dev/null)"
    if uc_locked "$_f"; then
      UC_LOCKED=$((UC_LOCKED + 1))
    fi
  done
  UC_NOW=${UC_NOW# }
  UC_REQUEST=$(cat "$UC_STATE" 2>/dev/null)
  set -- $UC_REQUEST
  if [ -f "$UC_MODES" ] && [ "$1" = "active" ]; then
    if [ "$UC_LOCKED" != "$UC_TOTAL" ]; then
      UC_SUMMARY="loose"
    elif [ "$UC_NOW" = "$3 $4 $5" ]; then
      UC_SUMMARY="active $2"
    else
      UC_SUMMARY="foreign"
    fi
  elif [ ! -f "$UC_MODES" ] && [ "$UC_LOCKED" -gt 0 ]; then
    UC_SUMMARY="busy"
  else
    UC_SUMMARY="off"
  fi
}
