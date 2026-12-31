#!/bin/bash
# Sets up a Mi TV over ADB. Every change it makes is written down and can be undone.
set -u
cd "$(dirname "$0")"
command -v adb >/dev/null || PATH="$PATH:$HOME/Library/Android/sdk/platform-tools"
command -v adb >/dev/null || { echo "adb is missing. Install it with: brew install --cask android-platform-tools"; exit 1; }
mkdir -p state
SOFA=tv.sofa.home

# Ads, tracking and store-front rows on Mi TVs. The TV works normally without them.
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
com.google.android.apps.tv.launcherx|Google TV home"

die() { echo "$*" >&2; exit 1; }
tv() { adb -s "$DEV" shell "$@" </dev/null | tr -d '\r'; }
yes() { local a; read -r -p "$1 [y/N] " a </dev/tty && [[ $a == [yY]* ]]; }

pick() {
  DEV="${TV:-$(cat state/device 2>/dev/null)}"
  [ -n "$DEV" ] || die "Connect first: ./tv.sh connect 192.168.1.50"
  [ "$(adb -s "$DEV" get-state 2>/dev/null)" = device ] || { [[ $DEV == *:* ]] && adb connect "$DEV" >/dev/null 2>&1; }
  [ "$(adb -s "$DEV" get-state 2>/dev/null)" = device ] || die "The TV at $DEV is not answering. Is it on, with USB debugging allowed?"
  LOG="state/disabled-$(echo "$DEV" | tr -c 'A-Za-z0-9.\n' _).txt"
  WAS="${LOG/disabled-/home-}"
  touch "$LOG"
}
on() { tv pm list packages -e | grep -qx "package:$1"; }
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
home_now() { tv cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME | grep / | tail -1; }
is_home() { [[ $(home_now) == $SOFA/* ]]; }

case "${1:-help}" in
connect)
  [ -n "${2:-}" ] || die "Usage: ./tv.sh connect 192.168.1.50   (TV: Settings > Network)"
  A=$2; [[ $A == *:* ]] || A=$A:5555
  adb connect "$A"
  echo "If the TV asks, tick Always allow and choose Allow. Waiting up to 40 seconds…"
  for _ in $(seq 40); do [ "$(adb -s "$A" get-state 2>/dev/null)" = device ] && break; sleep 1; done
  [ "$(adb -s "$A" get-state 2>/dev/null)" = device ] || die "Not connected. Check the address and that USB debugging is on."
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
  tv appops set $SOFA SYSTEM_ALERT_WINDOW allow
  tv dumpsys deviceidle whitelist +$SOFA >/dev/null
  tv am start -n $SOFA/.HomeActivity >/dev/null
  echo "Installed. Scan the code on the TV with a phone. When the TV then asks to allow debugging, tick Always allow." ;;
stremio)
  pick
  on com.stremio.one && { echo "Stremio is already installed."; exit; }
  tv am start -a android.intent.action.VIEW -d 'market://details?id=com.stremio.one' >/dev/null
  echo "The Play Store is open at Stremio on the TV. Choose Install there, then sign in." ;;
clean) pick; clean "$ADS"; yes "Go through the optional apps too?" && clean "$EXTRA"; echo "Done. Undo any time: ./tv.sh undo" ;;
home)
  pick
  on $SOFA || die "Install it first: ./tv.sh install"
  is_home || home_now > "$WAS"
  tv cmd package set-home-activity $SOFA/.HomeActivity
  is_home && echo "Sofa is now the home screen." || echo "The TV kept its own home screen as the default."
  tv am start -a android.intent.action.MAIN -c android.intent.category.HOME >/dev/null; sleep 2
  echo "Press Home on the real TV remote now. If the old screen comes back, it has to be turned off."
  if yes "Did the old home screen come back?"; then
    # Never leave the TV without a working home screen.
    [ -n "$(tv pidof $SOFA)" ] || die "Sofa is not running, so nothing was turned off."
    while IFS='|' read -r p name <&3; do on "$p" && yes "Turn off $name ($p)?" && off "$p"; done 3<<< "$HOMES"
    tv am start -a android.intent.action.MAIN -c android.intent.category.HOME >/dev/null; sleep 2
    is_home || { echo "Sofa did not take over, so the old home screens are being turned back on."
      echo "$HOMES" | cut -d'|' -f1 | while read -r p; do grep -qx "$p" "$LOG" && tv pm enable "$p"; done; exit 1; }
    echo "Sofa is the home screen."
  fi ;;
undo)
  pick
  LEFT=""
  while read -r p <&3; do
    [ -n "$p" ] || continue
    if tv pm enable "$p" 2>&1 | grep -q enabled; then echo "  on: $p"; else echo "  could not turn on: $p"; LEFT="$LEFT$p"$'\n'; fi
  done 3< "$LOG"
  printf %s "$LEFT" > "$LOG"
  if [ -s "$WAS" ]; then tv cmd package set-home-activity "$(cat "$WAS")" >/dev/null; echo "  home screen: $(home_now)"; fi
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
