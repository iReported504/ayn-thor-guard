# common.sh - what every Thor Guard script shares. It does not run by itself: each script sources it
# after setting DIR, the app's folder.
export PATH=/system/bin:/system/xbin:/vendor/bin:$PATH
umask 022

# ---------------------------------------------------------------------------------------------
# Tested system. Thor Guard touches parts of the system with root permissions. Before turning on,
# each function checks that the parts it uses are exactly those of the console it was tested on.
# If AYN changes a single one, that function does not turn on. The fingerprint has to be the same
# as in Compat.java.
TESTED_FINGERPRINT="qti/kalama/kalama:13/TKQ1.231222.001/eng.Thor.20260206.163241:user/release-keys"
TESTED_KERNEL="5.15.123-android13-8-gafd857749d1f"
# sha256 of each file:
TESTED_LMKD="00721b5df0e22a83b7bcc170f693d3543835af4af31c33792c0326d4a40c5fed"
TESTED_LMKD_CONFIG="c903dad15570f26775554fc381fa3b0b9f902eda73678f3efb8b157524afee18"
TESTED_FRAMEWORK="2d2cad9bbfc1e856440e2b99beefacdcdf927981414d8478d0327f20bdfc0903"
TESTED_ASSISTANT="b199e43eb8b3ff63045da955a996693103d7e6d2bc6b7830d079421f47729822"
TESTED_PSERVICE="8a0b75b44f0139843f2608f1ac7946ed1184cb126ed2777ee2bc2fb509357be4"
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
# table may keep values the properties no longer have (seen on the Thor on 7 December 2026: the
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
  [ -f "$DIR/memory.on" ] || [ -f "$DIR/guard.pid" ] || [ -f "$UC_MODES" ]
}

sentinel_running() {
  _p=$(cat "$DIR/sentinel.pid" 2>/dev/null)
  [ -n "$_p" ] && grep -q "sentinel.sh" "/proc/$_p/cmdline" 2>/dev/null
}

sentinel_start() {
  sentinel_running && return 0
  nohup setsid sh "$DIR/sentinel.sh" > /dev/null 2>&1 < /dev/null &
}
