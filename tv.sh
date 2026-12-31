#!/bin/bash
# Sets up an Android TV or Google TV over ADB. Every change it makes is written down and can be undone.
set -uo pipefail
cd "$(dirname "$0")"
command -v adb >/dev/null || PATH="$PATH:$HOME/Library/Android/sdk/platform-tools"
command -v adb >/dev/null || { echo "adb is missing. Install it with: brew install --cask android-platform-tools"; exit 1; }
mkdir -p state
SOFA=tv.sofa.home

# Ads, tracking and store-front rows. Only what a TV has is offered; the Xiaomi ones are only on Mi TVs.
ADS="com.mitv.tvhome.michannel|PatchWall channel rows
com.mitv.tvhome.mitvplus|Mi TV+ free channels
com.mitv.tvhome.oemtab|PatchWall promo tab
com.xiaomi.statistic|Xiaomi usage tracking
com.google.android.tvrecommendations|Home screen recommendations
com.google.android.leanbacklauncher.recommendations|Home screen recommendations (older)
com.google.android.feedback|Google feedback
com.android.tv.feedbackconsent|Usage reporting"
# Apps some families do use.
EXTRA="com.xiaomi.mimusic2|Mi Music
com.xm.webcontent|Xiaomi web content
com.google.android.play.games|Play Games
com.google.android.videos|Google Play Movies
com.google.android.youtube.tvmusic|YouTube Music"
HOMES="com.mitv.tvhome.atv|PatchWall home
com.google.android.tvlauncher|Android TV home
com.google.android.apps.tv.launcherx|Google TV home, a remote's YouTube button may stop working
com.google.android.tungsten.setupwraith|Google TV setup, which can bring the old home back"

die() { echo "$*" >&2; exit 1; }
tv() { adb -s "$DEV" shell "$@" </dev/null | tr -d '\r'; }
yes() { local a; read -r -p "$1 [y/N] " a </dev/tty && [[ $a == [yY]* ]]; }

pick() {
  DEV="${TV:-$(cat state/device 2>/dev/null)}"
  [ -n "$DEV" ] || die "Connect first: ./tv.sh connect 192.168.1.50"
  [ "$(adb -s "$DEV" get-state 2>/dev/null)" = device ] || { [[ $DEV == *:* ]] && adb connect "$DEV" >/dev/null 2>&1; }
  [ "$(adb -s "$DEV" get-state 2>/dev/null)" = device ] || die "The TV at $DEV is not answering. Is it on, with USB debugging allowed?"
}
records() {
  pick
  ID=$(tv settings get secure android_id) && [[ $ID =~ ^[0-9a-fA-F]{1,16}$ && ! $ID =~ ^0+$ ]] ||
    die "Could not identify the TV at $DEV. No changes made."
  LOG="state/$ID/disabled.txt"
  WAS="state/$ID/home.txt"
  mkdir -p "state/$ID" && touch "$LOG" || die "Cannot write undo records for this TV."
}
on() { tv pm list packages -e | grep -x "package:$1" >/dev/null; }
off() {
  if tv pm disable-user --user 0 "$1" 2>&1 | grep -q disabled; then
    grep -qx "$1" "$LOG" || echo "$1" >> "$LOG"
    echo "  off: $1"
  else echo "  the TV refused: $1"; fi
}
clean() {
  while IFS='|' read -r p name <&3; do
    on "$p" || continue
    yes "Turn off $name ($p)?" && off "$p"
  done 3<<< "$1"
}
KEYS=$SOFA/$SOFA.Keys
# Android may write the name in full or as $SOFA/.Keys, so it is read back in full.
services() { local l; l=$(tv settings get secure enabled_accessibility_services) || return 1; [ "$l" = null ] && l=; echo "${l//$SOFA\/.Keys/$KEYS}"; }
# Android 13 let accessibility services press the arrows, so newer TVs can work without debugging.
keys_on() {
  local sdk l
  sdk=$(tv getprop ro.build.version.sdk)
  [[ $sdk =~ ^[0-9]+$ ]] && [ "$sdk" -ge 33 ] && l=$(services) || return 0
  [[ :$l: == *:$KEYS:* ]] && return 0
  echo "On this TV, Sofa can press the arrows and type without debugging, using an accessibility service."
  echo "Android lets such a service read what is on screen."
  yes "Turn it on?" || return 0
  tv settings put secure enabled_accessibility_services "${l:+$l:}$KEYS" &&
    tv settings put secure accessibility_enabled 1 && [[ :$(services): == *:$KEYS:* ]] ||
    echo "Warning: the TV did not turn it on."
}
# Takes Sofa out of the list and leaves any other service alone.
keys_off() {
  local l rest
  l=$(services) || die "Could not read the TV's accessibility services. Run undo again."
  [[ :$l: == *:$KEYS:* ]] || return 0
  rest=$(tr : '\n' <<< "$l" | grep -vx "$KEYS" | paste -sd: -)
  if [ -n "$rest" ]; then tv settings put secure enabled_accessibility_services "$rest"
  else tv settings delete secure enabled_accessibility_services >/dev/null; fi || die "Could not turn off Sofa's service. Run undo again."
  echo "  off: Sofa's accessibility service"
}
home_now() { tv cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME | grep / | tail -1; }
is_home() { [[ $(home_now) == $SOFA/* ]]; }

case "${1:-help}" in
connect)
  [ -n "${2:-}" ] || die "Usage: ./tv.sh connect 192.168.1.50   (TV: Settings > Network)"
  A=$2; [[ $A == *:* ]] || A=$A:5555
  adb connect "$A"
  echo "If the TV asks, tick Always allow and choose Allow. Waiting up to 40 seconds…"
  for _ in $(seq 40); do [ "$(adb -s "$A" get-state 2>/dev/null)" = device ] && break; sleep 1; done
  [ "$(adb -s "$A" get-state 2>/dev/null)" = device ] || die "Not connected. Check the address and that USB debugging is on.
If the TV only offers Wireless debugging: run  adb pair ADDRESS:PORT  with the code it shows,
then  ./tv.sh connect  with the address and port on its Wireless debugging screen."
  echo "$A" > state/device; pick
  echo "Connected to $(tv getprop ro.product.model), Android $(tv getprop ro.build.version.release)" ;;
look)
  pick
  ALL=$(tv pm list packages); LIVE=$(tv pm list packages -e)
  for set in "Ads and tracking:$ADS" "Optional apps:$EXTRA" "Home screens:$HOMES"; do
    echo "${set%%:*}"
    echo "${set#*:}" | while IFS='|' read -r p name; do
      grep -qx "package:$p" <<< "$ALL" || continue
      grep -qx "package:$p" <<< "$LIVE" && s="on " || s="off"
      echo "  [$s] $name  ($p)"
    done
  done
  tv pm list packages > "state/all-packages.txt"
  echo "Full app list saved to state/all-packages.txt" ;;
install)
  pick
  [ -f sofa.apk ] || ./build.sh || exit 1
  adb -s "$DEV" install -r sofa.apk || die "Install failed."
  # A UID override comes first and takes precedence over the package setting.
  tv appops set $SOFA SYSTEM_ALERT_WINDOW allow &&
    tv appops get $SOFA SYSTEM_ALERT_WINDOW | sed -n '1p' | grep -q 'SYSTEM_ALERT_WINDOW: allow' ||
    echo "Warning: this TV did not let Sofa appear over other apps, so the phone may not open apps while another is on screen."
  tv dumpsys deviceidle whitelist +$SOFA >/dev/null &&
    tv dumpsys deviceidle whitelist | grep -F "user,$SOFA," >/dev/null ||
    echo "Warning: this TV did not confirm the idle exemption, so it may stop the phone remote after a while."
  tv am start -n $SOFA/.HomeActivity >/dev/null || die "Sofa was installed but could not be opened."
  keys_on
  echo "Installed. Scan the code on the TV with a phone. If the TV then asks to allow debugging, tick Always allow." ;;
stremio)
  pick
  on com.stremio.one && { echo "Stremio is already installed."; exit; }
  tv am start -a android.intent.action.VIEW -d 'market://details?id=com.stremio.one' >/dev/null
  echo "The Play Store is open at Stremio on the TV. Choose Install there, then sign in." ;;
clean) records; clean "$ADS"; yes "Go through the optional apps too?" && clean "$EXTRA"; echo "Done. Undo any time: ./tv.sh undo" ;;
home)
  records
  on $SOFA || die "Install it first: ./tv.sh install"
  is_home || home_now > "$WAS"
  tv cmd package set-home-activity $SOFA/.HomeActivity
  is_home && echo "Sofa is now the home screen." || echo "The TV kept its own home screen as the default."
  tv am start -a android.intent.action.MAIN -c android.intent.category.HOME >/dev/null; sleep 2
  echo "Press Home on the real TV remote now. If the old screen comes back, it has to be turned off."
  if yes "Did the old home screen come back?"; then
    # Never leave the TV without a working home screen.
    [ -n "$(tv pidof $SOFA)" ] || die "Sofa is not running, so nothing was turned off."
    # Other makers ship their own home screen, so offer the one this TV was using too.
    OLD=$(cut -d/ -f1 "$WAS"); LIST=$HOMES
    case $OLD in ""|android|$SOFA|*settings*) ;; *) grep -q "^$OLD|" <<< "$HOMES" || LIST="$OLD|this TV's own home screen
$HOMES" ;; esac
    while IFS='|' read -r p name <&3; do on "$p" && yes "Turn off $name ($p)?" && off "$p"; done 3<<< "$LIST"
    tv am start -a android.intent.action.MAIN -c android.intent.category.HOME >/dev/null; sleep 2
    is_home || { echo "Sofa did not take over, so the old home screens are being turned back on."
      echo "$LIST" | cut -d'|' -f1 | while read -r p; do grep -qx "$p" "$LOG" && tv pm enable "$p"; done; exit 1; }
    echo "Sofa is the home screen."
  fi ;;
undo)
  records
  # An old address alone cannot tell us which TV owns these records.
  for file in state/disabled-*.txt state/home-*.txt; do
    [ -s "$file" ] || continue
    old=${file#*-}
    apps="state/disabled-$old"
    home="state/home-$old"
    [[ $file == "$home" && -s $apps ]] && continue
    yes "Do the old records for ${old%.txt} belong to this TV ($DEV, ID $ID)?" || continue
    if [ -s "$home" ]; then
      [ ! -s "$WAS" ] || cmp -s "$home" "$WAS" || die "Different saved home screens. Undo this TV first, skipping $old."
      mv "$home" "$WAS" || die "Cannot save $home for this TV."
    fi
    if [ -s "$apps" ]; then
      cat "$apps" >> "$LOG" && : > "$apps" || die "Cannot save $apps for this TV."
    fi
  done
  keys_off
  [ -s "$LOG" ] || [ -s "$WAS" ] || { echo "No undo records for this TV."; exit 0; }
  LEFT=""
  while read -r p <&3; do
    [ -n "$p" ] || continue
    if tv pm enable "$p" 2>&1 | grep -q enabled; then echo "  on: $p"; else echo "  could not turn on: $p"; LEFT="$LEFT$p"$'\n'; fi
  done 3< "$LOG"
  printf %s "$LEFT" > "$LOG"
  if [ -s "$WAS" ]; then
    old=$(cat "$WAS") && tv cmd package set-home-activity "$old" >/dev/null &&
      now=$(home_now) && [ "$now" = "$old" ] || die "Could not restore $old. Run undo again."
    echo "  home screen: $now"
    : > "$WAS"
  fi
  [ -z "$LEFT" ] || die "Some apps are still off. Run undo again, or turn them on in the TV's app settings."
  echo "Everything this script turned off is back on." ;;
*) cat <<'H'
./tv.sh connect IP   Connect to the TV
./tv.sh look         Show what is on it. Changes nothing
./tv.sh install      Install the Sofa home screen and phone remote
./tv.sh stremio      Open Stremio in the TV's Play Store
./tv.sh clean        Turn off ads and tracking, asking about each one
./tv.sh home         Make Sofa the home screen
./tv.sh undo         Turn everything back on
H
esac
