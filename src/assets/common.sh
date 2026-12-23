# common.sh - what every Thor Guard script shares. It does not run by itself: each script sources it
# after setting DIR, the app's folder.
export PATH=/system/bin:/system/xbin:/vendor/bin:$PATH
umask 022

# ---------------------------------------------------------------------------------------------
# Tested system. Thor Guard touches parts of the system with root permissions. Before turning on,
# each function checks that the parts it uses are exactly those of the console it was tested on.
# If AYN changes a single one, that function does not turn on. Each fingerprint has to be in
# Compat.java too.
TESTED_FINGERPRINT="qti/kalama/kalama:13/TKQ1.231222.001/eng.Thor.20260206.163241:user/release-keys"
TESTED_KERNEL="5.15.123-android13-8-gafd857749d1f"
# sha256 of each file:
TESTED_LMKD="00721b5df0e22a83b7bcc170f693d3543835af4af31c33792c0326d4a40c5fed"
TESTED_LMKD_CONFIG="c903dad15570f26775554fc381fa3b0b9f902eda73678f3efb8b157524afee18"
TESTED_FRAMEWORK="2d2cad9bbfc1e856440e2b99beefacdcdf927981414d8478d0327f20bdfc0903"
TESTED_ASSISTANT="b199e43eb8b3ff63045da955a996693103d7e6d2bc6b7830d079421f47729822"
TESTED_PSERVICE="8a0b75b44f0139843f2608f1ac7946ed1184cb126ed2777ee2bc2fb509357be4"
# Firmware 1.0.0.492: the same checks with its own values. The lines above are the ones tested on
# 1.0.0.377 and stay as they are; on 1.0.0.492 the values that changed replace them here (the lmkd
# configuration and pservice are the same files in both).
TESTED_FINGERPRINT_492="qti/kalama/kalama:13/TKQ1.231222.001/eng.Thor.20261211.192957:user/release-keys"
# Set only on 1.0.0.492: there Memory writes lmkd's properties itself (see "Memory on 1.0.0.492").
LMKD_DIRECT=""
if [ "$(getprop ro.build.fingerprint)" = "$TESTED_FINGERPRINT_492" ]; then
  LMKD_DIRECT=1
  TESTED_FINGERPRINT=$TESTED_FINGERPRINT_492
  TESTED_KERNEL="5.15.123-android13-8-gb1b7ee769df1-dirty"
  TESTED_LMKD="8eb74a09525750c8ae8712b5b08d3409912b5f47f9f94c698c052051d150e1ec"
  TESTED_FRAMEWORK="1ed8f19dbda2e6e2beac98243e3a03cbc9d18a6795082d5b167e24677b3b385e"
  TESTED_ASSISTANT="8f592def015c555c4f6d92ea2dbda60d028e9cbecb3d3ce0c8e3f44080e923dc"
fi
F_LMKD=/system/bin/lmkd
F_LMKD_CONFIG=/vendor/etc/perf/perfconfigstore.xml
F_FRAMEWORK=/system/framework/services.jar
F_ASSISTANT=/system/app/DualScreenAssistant/DualScreenAssistant.apk
F_PSERVICE=/system/bin/pservice

SUPPORTED="$DIR/supported.txt"

. "$DIR/uc_common.sh"

sha256_of() {
  sha256sum "$1" 2>/dev/null | cut -d' ' -f1
}

# supported_compute: leaves in supported.txt whether each function can be turned on on this console
# ("ok" or a reason code that the app turns into text), plus the underclock data the screen needs.
# It is computed once per boot: /system does not change without a reboot.
supported_compute() {
  _b=$(cat /proc/sys/kernel/random/boot_id 2>/dev/null)
  if [ -f "$SUPPORTED" ] && grep -q "^boot $_b\$" "$SUPPORTED" 2>/dev/null; then
    return 0
  fi
  _m=ok
  _r=ok
  _u=ok
  if [ "$(getprop ro.build.fingerprint)" != "$TESTED_FINGERPRINT" ]; then
    _m="firmware"
    _r=$_m
    _u=$_m
  else
    if [ "$(sha256_of $F_LMKD)" != "$TESTED_LMKD" ]; then
      _m="lmkd"
    elif [ "$(sha256_of $F_LMKD_CONFIG)" != "$TESTED_LMKD_CONFIG" ]; then
      _m="lmkd_config"
    fi
    if [ "$(sha256_of $F_FRAMEWORK)" != "$TESTED_FRAMEWORK" ]; then
      _r="framework"
    elif [ "$(sha256_of $F_ASSISTANT)" != "$TESTED_ASSISTANT" ]; then
      _r="assistant"
    fi
    if [ "$(uname -r)" != "$TESTED_KERNEL" ]; then
      _u="kernel"
    elif [ "$(sha256_of $F_PSERVICE)" != "$TESTED_PSERVICE" ]; then
      _u="pservice"
    fi
  fi
  {
    echo "boot $_b"
    echo "supported_memory=$_m"
    echo "supported_retention=$_r"
    echo "supported_underclock=$_u"
    uc_data
    storage_info
  } > "$SUPPORTED.tmp" && mv -f "$SUPPORTED.tmp" "$SUPPORTED"
}

# supported FUNCTION: prints "ok" or the reason code why that function does not turn on here.
supported() {
  supported_compute
  sed -n "s/^supported_$1=//p" "$SUPPORTED" 2>/dev/null
}

# ---------------------------------------------------------------------------------------------
# Memory (lmkd)
#
# lmkd does not read the device_config table. It reads the persist.device_config.lmkd_native.*
# properties, which Android copies from that table every time a key CHANGES. After a reboot the
# table may keep values the properties no longer have (seen on the Thor: the
# app said "on" and lmkd was running stock). That is why the state is always read from the
# properties, and why a value is deleted before it is set: setting the same value the table
# already holds notifies nobody.
lmkd_prop() {
  getprop "persist.device_config.lmkd_native.$1"
}

memory_set() {
  [ "$(lmkd_prop use_new_strategy)" = "false" ] && [ "$(lmkd_prop critical)" = "201" ]
}

memory_clean() {
  [ -z "$(lmkd_prop use_new_strategy)" ] && [ -z "$(lmkd_prop critical)" ]
}

# wait_for COMMAND: repeats the command until it succeeds, for no more than about 3 seconds.
# Android copies the table to the properties a moment after each change.
wait_for() {
  _i=0
  while [ $_i -lt 15 ]; do
    "$@" && return 0
    sleep 0.2
    _i=$((_i + 1))
  done
  return 1
}

# Applies the two settings and makes lmkd reload. Returns 1 if the properties never change.
memory_apply() {
  device_config delete lmkd_native use_new_strategy > /dev/null 2>&1
  device_config delete lmkd_native critical > /dev/null 2>&1
  device_config put lmkd_native use_new_strategy false
  device_config put lmkd_native critical 201
  wait_for memory_set || return 1
  # lmkd only reloads when one of the settings it watches changes. This one changes nothing else.
  device_config delete lmkd_native kill_timeout_ms > /dev/null 2>&1
  device_config put lmkd_native kill_timeout_ms 101
  : > "$DIR/memory.on"
  return 0
}

# Puts lmkd back as it ships. It only deletes settings, so it is valid on any firmware.
# With "no_reload" it does not wait for lmkd to read the change: used when the console shuts down.
memory_remove() {
  for _k in use_new_strategy critical; do
    device_config delete lmkd_native $_k > /dev/null 2>&1
  done
  if ! wait_for memory_clean; then
    # The table did not have the keys, so deleting notified nobody: they are set and then deleted.
    for _k in use_new_strategy critical; do
      _v=$(lmkd_prop $_k)
      [ -n "$_v" ] || continue
      device_config put lmkd_native $_k "$_v"
      device_config delete lmkd_native $_k > /dev/null 2>&1
    done
    wait_for memory_clean
  fi
  if [ "$1" != "no_reload" ]; then
    # Changing kill_timeout_ms is what makes lmkd reload.
    device_config delete lmkd_native kill_timeout_ms > /dev/null 2>&1
    device_config put lmkd_native kill_timeout_ms 101
  fi
  device_config delete lmkd_native kill_timeout_ms > /dev/null 2>&1
  rm -f "$DIR/memory.on" "$DIR/memory.error" 2>/dev/null
}

# ---------------------------------------------------------------------------------------------
# Memory on 1.0.0.492
#
# On 1.0.0.492 Google Play services rewrites the whole lmkd_native space of the device_config table
# (minutes after each boot, and later too) and every key that is not its own goes, with its
# property. Measured there: the two properties written with setprop, with no row in the table, are
# left alone by that rewrite, and lmkd reads them again each time it reloads. So on that firmware
# the two values go straight into the properties and never into the table, and lmkd is told to
# reload through lmkd.reinit, the property its own init file watches. kill_timeout_ms is not touched.
# The functions above stay as they are for 1.0.0.377; here they are replaced only on 1.0.0.492.
if [ -n "$LMKD_DIRECT" ]; then
  # True once the reload that was asked for has been taken: the reload empties lmkd.reinit again.
  lmkd_idle() {
    [ -z "$(getprop lmkd.reinit)" ]
  }

  # Rows of the table path (an earlier build, or 1.0.0.377's way) must not stay: the next rewrite
  # would delete them and empty the properties with them. Prints nothing; true if it deleted any.
  lmkd_table_clear() {
    case "$(device_config list lmkd_native 2>/dev/null)" in
      *use_new_strategy=*|*critical=*|*kill_timeout_ms=*) ;;
      *) return 1 ;;
    esac
    for _k in use_new_strategy critical kill_timeout_ms; do
      device_config delete lmkd_native $_k > /dev/null 2>&1
    done
    return 0
  }

  # Applies the two settings and makes lmkd reload. Returns 1 if a property is refused, if the
  # reload is not taken, or if lmkd is another process afterwards (it restarted: with these values
  # kept it could restart at every boot, so the caller removes them at once).
  memory_apply() {
    # The properties of deleted rows empty a moment later: they are given that moment first.
    lmkd_table_clear && sleep 1
    _lp=$(pidof lmkd)
    [ -n "$_lp" ] || return 1
    setprop persist.device_config.lmkd_native.use_new_strategy false || return 1
    setprop persist.device_config.lmkd_native.critical 201 || return 1
    memory_set || return 1
    setprop lmkd.reinit 1 || return 1
    wait_for lmkd_idle || return 1
    sleep 0.3
    [ "$(pidof lmkd)" = "$_lp" ] || return 1
    : > "$DIR/memory.on"
    rm -f "$DIR/memory.off"
    return 0
  }

  # Puts lmkd back as it ships: the two properties emptied (a property cannot be deleted; empty is
  # what Android itself leaves when a key goes, and lmkd then takes its own value). With
  # "no_reload" lmkd is not told: used when the console shuts down. memory.off says "being removed
  # on purpose" from before the first property is emptied until the marker is gone, so that the
  # check of every minute, if it runs in between, does not take it for a loss and put them back.
  # After an uninstall this runs from the sentinel's memory with the app's folder gone, so nothing
  # here may need the folder: the mark is left only if it is there, and with "echo", never with ":".
  # (In this shell a redirection that fails on ":" ends the whole script: the sentinel died on
  # such a line once and the two properties stayed.)
  memory_remove() {
    [ -d "$DIR" ] && echo off > "$DIR/memory.off" 2>/dev/null
    setprop persist.device_config.lmkd_native.use_new_strategy ""
    setprop persist.device_config.lmkd_native.critical ""
    # (Not at shutdown, where every moment counts: a row left there only waits for the next rewrite.)
    [ "$1" = "no_reload" ] || lmkd_table_clear
    if ! wait_for memory_clean; then
      # Something still holds a value: the way of the table, which sets it and then deletes it.
      for _k in use_new_strategy critical; do
        _v=$(lmkd_prop $_k)
        [ -n "$_v" ] || continue
        device_config put lmkd_native $_k "$_v"
        device_config delete lmkd_native $_k > /dev/null 2>&1
      done
      wait_for memory_clean
    fi
    if [ "$1" != "no_reload" ]; then
      setprop lmkd.reinit 1
    fi
    rm -f "$DIR/memory.on" "$DIR/memory.error" 2>/dev/null
    rm -f "$DIR/memory.off" 2>/dev/null
  }

  # memory_restore: for the check of every minute. Memory is on (memory.on) but the two properties
  # are empty and nobody of this app emptied them: they are put back, with a line in the journal,
  # instead of leaving Memory off without a word. It lets go (returns 1, and the caller turns Memory
  # off as before) when other values are there, when this app is removing them (memory.off), after
  # 5 times in one boot, or when putting them back fails.
  memory_restore() {
    memory_clean || return 1
    [ -f "$DIR/memory.off" ] && return 1
    if ! wd_lock; then
      # Another script is starting or stopping the pieces: the next check looks again.
      return 0
    fi
    # Memory may have been turned off while this waited for the lock.
    if [ ! -f "$DIR/memory.on" ] || ! memory_clean || [ -f "$DIR/memory.off" ]; then
      wd_unlock
      memory_set
      return
    fi
    _rb=""
    _rn=0
    read -r _rb _rn 2>/dev/null < "$DIR/memory.restored"
    [ "$_rb" = "$(cat "$WD_BOOTID" 2>/dev/null)" ] || _rn=0
    case "$_rn" in ''|*[!0-9]*) _rn=0 ;; esac
    if [ $_rn -ge 5 ]; then
      wd_unlock
      wd_note "memory: lmkd's values are gone again, not put back (already $_rn times this boot)"
      echo "lmkd_not_applied" > "$DIR/memory.error"
      return 1
    fi
    _rn=$((_rn + 1))
    echo "$(cat "$WD_BOOTID" 2>/dev/null) $_rn" > "$DIR/memory.restored"
    if memory_apply; then
      wd_unlock
      wd_note "memory: lmkd's values were gone, put back ($_rn this boot)"
      return 0
    fi
    memory_remove
    wd_unlock
    echo "lmkd_not_applied" > "$DIR/memory.error"
    wd_note "memory: lmkd's values were gone and could not be put back"
    return 1
  }
fi

# ---------------------------------------------------------------------------------------------
# Retention (AYN's list)

# AYN's list as it was before Thor Guard used it. It is kept in SAVED and in a file, in case the
# watcher dies without being able to give it back. Only package-name characters are accepted.
whitelist_save() {
  _v=$(settings get system app_whiteList 2>/dev/null | tr -cd 'A-Za-z0-9._,')
  [ "$_v" = "null" ] && _v=""
  case ",$_v," in
    *,com.thorguard.app,*)
      # It is already ours (the watcher died without cleaning up): the earlier one is the saved one.
      SAVED=$(tr -cd 'A-Za-z0-9._,' < "$DIR/whitelist.saved" 2>/dev/null)
      ;;
    *)
      SAVED=$_v
      echo "$SAVED" > "$DIR/whitelist.saved"
      ;;
  esac
}

# Leaves AYN's list as it was before: with whatever it had, or deleted.
whitelist_restore() {
  if [ -n "$SAVED" ]; then
    settings put system app_whiteList "$SAVED" > /dev/null 2>&1
  else
    settings delete system app_whiteList > /dev/null 2>&1
  fi
}

# ---------------------------------------------------------------------------------------------
# Sentinel

anything_on() {
  [ -f "$DIR/memory.on" ] || [ -f "$DIR/guard.pid" ] || [ -f "$UC_MODES" ] || [ -f "$DIR/watchdog.pid" ] || [ -f "$DIR/watchdog_twin.pid" ]
}

sentinel_running() {
  _p=$(cat "$DIR/sentinel.pid" 2>/dev/null)
  [ -n "$_p" ] && grep -q "sentinel.sh" "/proc/$_p/cmdline" 2>/dev/null
}

sentinel_start() {
  sentinel_running && return 0
  nohup setsid sh "$DIR/sentinel.sh" > /dev/null 2>&1 < /dev/null &
}

# ---------------------------------------------------------------------------------------------
# Freeze watchdog. watchdog.sh runs twice as root, the main one and its twin (WDROLE=twin),
# next to screen.sh, which tells them what is on each screen. They run only while Memory is really
# applied (memory.on), and each one stops by itself when its stop file shows up or when its own
# script disappears (uninstall, data cleared). The mode is in watchdog.mode, written by the app
# (nolimit, line512 or prudent; the watchdog takes anything else as line512). With watchdog.dry
# present (test door only) they write down what they would close and close nothing.
# The pieces, by the name of their files: watchdog, watchdog_twin and screen.
WD_PIECES="screen watchdog watchdog_twin"
# This boot's id (the PC tests give a file of their own: the PC has none).
WD_BOOTID=${WD_BOOTID:-/proc/sys/kernel/random/boot_id}

# wd_alive PIECE: true while that piece runs (its pid file names a live process of that script).
wd_alive() {
  _p=$(cat "$DIR/$1.pid" 2>/dev/null)
  case "$_p" in ''|*[!0-9]*) return 1 ;; esac
  case $1 in screen) _n=screen.sh ;; *) _n=watchdog.sh ;; esac
  grep -q "$_n" "/proc/$_p/cmdline" 2>/dev/null
}

# wd_lock / wd_unlock: one script at a time starts or stops the pieces (memory_on.sh at boot and
# status.sh once a minute can run at the same moment). The lock is a folder (mkdir either makes it
# or fails, never both) with an "owner" file: the owner's pid, the uptime in seconds when it was
# taken and the boot id. It is taken over when it is stale, because a lock nobody frees would keep
# the watchdog from ever starting again with Memory on:
# - left by another boot (the console was cut off with it held; a pid number means nothing then);
# - its owner is gone, or that pid is now another program (not one of this app's scripts);
# - older than 20 s (the longest holder, rearm.sh restarting the three pieces one by one, needs
#   about 11 s at worst);
# - no owner written 3 s after the folder appeared (its maker died in between).
# A waiter gives up after 6 s by the clock (the next check, a minute later, tries again).
wd_lock() {
  _bid=$(cat "$WD_BOOTID" 2>/dev/null)
  read -r _l0 _x < /proc/uptime
  _l0=${_l0%.*}
  while ! mkdir "$DIR/watchdog.lock" 2>/dev/null; do
    _lp=""
    _lt=""
    _lb=""
    read -r _lp _lt _lb 2>/dev/null < "$DIR/watchdog.lock/owner"
    read -r _lu _x < /proc/uptime
    _lu=${_lu%.*}
    _stale=0
    case "$_lp" in
      ''|*[!0-9]*) [ $((_lu - _l0)) -ge 3 ] && _stale=1 ;;
      *)
        if [ "$_lb" != "$_bid" ] || ! grep -q "$DIR/" "/proc/$_lp/cmdline" 2>/dev/null; then
          _stale=1
        else
          case "$_lt" in ''|*[!0-9]*) _stale=1 ;; *) [ $((_lu - _lt)) -gt 20 ] && _stale=1 ;; esac
        fi
        ;;
    esac
    if [ $_stale = 1 ]; then
      rm -rf "$DIR/watchdog.lock"
      wd_note "lock taken over (owner=${_lp:-none} taken_s=${_lt:-?} boot=${_lb:-?})"
    fi
    [ $((_lu - _l0)) -ge 6 ] && return 1
    [ $_stale = 1 ] || sleep 0.1
  done
  read -r _lu _x < /proc/uptime
  echo "$$ ${_lu%.*} $_bid" > "$DIR/watchdog.lock/owner"
  return 0
}

wd_unlock() {
  rm -rf "$DIR/watchdog.lock"
}

wd_act() {
  if [ -f "$DIR/watchdog.dry" ]; then echo dry; else echo close; fi
}

# wd_note TEXT: a line in the watchdog's journal, with the same clock (seconds since boot).
wd_note() {
  read -r _u _x < /proc/uptime
  echo "$_u $1" >> "$DIR/watchdog.log"
}

# wd_mark_boot: the closes' file counts time in seconds since boot, so it carries a "boot <boot id>"
# line before the first watchdog of each boot writes to it: the app takes as new only what comes
# after the mark of the boot it is in. Written only when the last mark is another boot's.
wd_mark_boot() {
  _b=$(cat "$WD_BOOTID" 2>/dev/null)
  [ "$(grep "^boot " "$DIR/watchdog.closed" 2>/dev/null | tail -n 1)" = "boot $_b" ] && return 0
  echo "boot $_b" >> "$DIR/watchdog.closed"
}

# wd_start_one PIECE [WHO]: starts that piece if it is not running. When the check of every minute
# (WHO=status) finds that a piece left its pid file behind, it had stopped without being asked:
# that goes in the journal. (At boot the pid files of the last boot are still there: not a fault.)
wd_start_one() {
  wd_alive $1 && return 0
  [ "$2" = status ] && [ -f "$DIR/$1.pid" ] && wd_note "restart piece=$1 by=$2 (it was not running)"
  rm -f "$DIR/$1.pid" "$DIR/$1.stop"
  # The screen list's heartbeat counts seconds since boot: one left by an earlier boot can be ahead
  # of the new clock and would look fresh to the watchdogs for hours. The new tracker writes its own
  # within a second; until then the list counts as old, as on a first start.
  [ $1 = screen ] && rm -f "$DIR/screen.beat"
  [ $1 = screen ] || wd_mark_boot
  case $1 in
    screen) nohup setsid sh "$DIR/screen.sh" > /dev/null 2>&1 < /dev/null & ;;
    watchdog) WDROLE=main nohup setsid sh "$DIR/watchdog.sh" $(wd_act) > /dev/null 2>&1 < /dev/null & ;;
    watchdog_twin) WDROLE=twin nohup setsid sh "$DIR/watchdog.sh" $(wd_act) > /dev/null 2>&1 < /dev/null & ;;
  esac
}

# wd_wake PIECE: the watchdog sleeps up to 2 s on its own pipe (.tickv_<pid>, the twin's .tickb_<pid>):
# a line written there wakes it at once, to see its stop file. The pipe is opened read-write, which
# never blocks, even if nobody reads it any more.
wd_wake() {
  _p=$(cat "$DIR/$1.pid" 2>/dev/null)
  case "$_p" in ''|*[!0-9]*) return 0 ;; esac
  case $1 in watchdog) _k=v ;; watchdog_twin) _k=b ;; *) return 0 ;; esac
  [ -p "$DIR/.tick${_k}_$_p" ] && echo stop 1<> "$DIR/.tick${_k}_$_p" 2>/dev/null
  return 0
}

# wd_stop_one PIECE: asks that piece to stop and waits for it, no more than about 3 seconds; then
# it is killed.
wd_stop_one() {
  wd_alive $1 || { rm -f "$DIR/$1.pid"; return 0; }
  : > "$DIR/$1.stop"
  _p=$(cat "$DIR/$1.pid" 2>/dev/null)
  wd_wake $1
  _i=0
  while wd_alive $1 && [ $_i -lt 30 ]; do
    sleep 0.1
    _i=$((_i + 1))
  done
  if wd_alive $1; then
    wd_kill $1
  fi
  rm -f "$DIR/$1.pid"
}

# wd_kill PIECE: kill -9 to the pid in that piece's pid file, read right here (only a whole number
# above 1), with a line in the journal. Only called when wd_alive has just said it is that script.
wd_kill() {
  _k=$(cat "$DIR/$1.pid" 2>/dev/null)
  case "$_k" in ''|*[!0-9]*) return 0 ;; esac
  [ "$_k" -gt 1 ] || return 0
  kill -9 "$_k" 2>/dev/null
  wd_note "stop piece=$1 killed (it did not stop in 3 s)"
}

# wd_start [WHO]: with Memory applied, starts whatever piece is missing. When neither watchdog is
# running, the closes' file is cut to its last 200 lines first (nobody is writing to it then).
wd_start() {
  [ -f "$DIR/memory.on" ] || return 0
  wd_lock || return 1
  # Memory may have been turned off while this waited for the lock (memory_off.sh holds it until
  # lmkd is back as it ships): then nothing starts.
  if [ ! -f "$DIR/memory.on" ] || ! memory_set; then
    wd_unlock
    return 0
  fi
  if ! wd_alive watchdog && ! wd_alive watchdog_twin && [ -f "$DIR/watchdog.closed" ]; then
    tail -n 200 "$DIR/watchdog.closed" > "$DIR/watchdog.closed.tmp" 2>/dev/null && mv -f "$DIR/watchdog.closed.tmp" "$DIR/watchdog.closed"
  fi
  for _w in $WD_PIECES; do
    wd_start_one $_w "$1"
  done
  wd_unlock
}

# wd_stop [held]: stops every piece. All three are asked at once and waited for together (no more
# than about 3 seconds); whatever is left then is killed. It stops them even if another script holds
# the lock for too long, and then leaves that script's lock alone. With "held" the caller already
# holds the lock (memory_off.sh keeps it until lmkd is back as it ships).
wd_stop() {
  _l=0
  if [ "$1" != held ]; then
    wd_lock && _l=1
  fi
  for _w in $WD_PIECES; do
    wd_alive $_w || continue
    : > "$DIR/$_w.stop"
    wd_wake $_w
  done
  _i=0
  while [ $_i -lt 30 ] && { wd_alive watchdog || wd_alive watchdog_twin || wd_alive screen; }; do
    sleep 0.1
    _i=$((_i + 1))
  done
  for _w in $WD_PIECES; do
    if wd_alive $_w; then
      wd_kill $_w
    fi
    rm -f "$DIR/$_w.pid"
  done
  [ $_l = 1 ] && wd_unlock
  return 0
}

# wd_restart: the two watchdogs again with the new code or mode, one after the other, so that one
# of them is always watching. The screen list is restarted only when its code changed ($1 = all).
wd_restart() {
  [ -f "$DIR/memory.on" ] || return 0
  wd_lock || return 1
  if [ ! -f "$DIR/memory.on" ] || ! memory_set; then
    wd_unlock
    return 0
  fi
  if [ "$1" = all ]; then
    wd_stop_one screen
    wd_start_one screen
  fi
  for _w in watchdog watchdog_twin; do
    wd_stop_one $_w
    wd_start_one $_w
    # The new one is reading the memory before the other one stops.
    sleep 1
  done
  wd_unlock
}

# wd_status: the lines of status.txt about the watchdog.
wd_status() {
  for _w in $WD_PIECES; do
    if wd_alive $_w; then echo "wd_$_w=running"; else echo "wd_$_w=stopped"; fi
  done
  echo "wd_mode=$(cat "$DIR/watchdog.mode" 2>/dev/null)"
  if [ -f "$DIR/watchdog.dry" ]; then echo "wd_dry=1"; else echo "wd_dry=0"; fi
}

# storage_info: for the report the user can send, the storage's UFS version and its two wear meters
# (read only). Written into supported.txt, so it is read once per boot, not every minute. To drop
# the wear meters from the report, delete this
# function and its call in supported_compute.
storage_info() {
  for _u in /sys/devices/platform/soc/*.ufshc; do
    [ -d "$_u" ] || continue
    echo "ufs_spec=$(cat "$_u/device_descriptor/specification_version" 2>/dev/null)"
    echo "ufs_wear=$(cat "$_u/health_descriptor/life_time_estimation_a" 2>/dev/null) $(cat "$_u/health_descriptor/life_time_estimation_b" 2>/dev/null)"
    break
  done
}
