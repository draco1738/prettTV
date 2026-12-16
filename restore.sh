#!/usr/bin/env bash
# Verify another Home before uninstalling prettTV for the original TV user only.
set -eu
if [ "$#" -gt 1 ] || { [ "$#" -eq 1 ] && [ "$1" != --stock-home ]; }; then
  echo 'Usage: restore.sh [--stock-home]' >&2
  exit 2
fi
cd "$(dirname "$0")"
source adb/common.sh

stock=com.google.android.apps.tv.launcherx
home=(-a android.intent.action.MAIN -c android.intent.category.HOME)
# --components avoids localized headings and priority metadata. Unknown, malformed,
# chooser and fallback components must never become launch targets.
valid_home() {
  [[ "$1" =~ ^[a-zA-Z][a-zA-Z0-9_.]*/[.a-zA-Z_][a-zA-Z0-9_.]*$ ]] || return 1
  case "$1" in
    android/*|*FallbackHome*|*ResolverActivity*|*ChooserActivity*) return 1 ;;
  esac
}
owner_active() {
  local user
  user=$(sh_ am get-current-user 2>&1) && [ "$user" = 0 ]
}
resolver() {
  sh_ cmd package resolve-activity --components --user 0 "${home[@]}" "$@" 2>&1
}
select_home() {
  local reply
  reply=$(sh_ cmd package set-home-activity --user 0 "$1" 2>&1) && [ "$reply" = Success ]
}
packages_for_owner() {
  local packages
  packages=$(sh_ pm list packages --user 0 2>&1) || return 1
  if grep -qv '^package:[a-zA-Z0-9_.-][a-zA-Z0-9_.-]*$' <<<"$packages"; then return 1; fi
  printf '%s\n' "$packages"
}
launch_home() {
  local reply
  reply=$(sh_ am start -W --user 0 "${home[@]}" "$@" 2>&1) || return 1
  # Android can report an error with a zero process exit status.
  awk -v target="$replacement" '
    /^Starting: Intent / || /^Warning: Activity not started, (its current task|intent has been delivered)/ {next}
    /^Status:[[:space:]]+ok$/ {ok++; next}
    /^Activity:/ && $2 == target && NF == 2 {next}
    /^LaunchState: (COLD|WARM|HOT|RELAUNCH|UNKNOWN)$/ {next}
    /^(ThisTime|TotalTime|WaitTime):[[:space:]]+[0-9]+$/ {next}
    /^Complete$/ {done++; next}
    NF {bad=1}
    END {exit !(ok==1 && done==1 && !bad)}
  ' <<<"$reply"
}
resumed_home() {
  local state
  state=$(sh_ dumpsys activity activities 2>&1) || return 1
  # Ignore task history. Reject conflicting resumed activities, including a
  # redirect to prettTV by the optional Home helper or another active display.
  awk -v target="$replacement" '
    /^[[:space:]]*(Error:|Failure |Permission Denial|SecurityException|Exception occurred|DUMP TIMEOUT)/ {bad=1}
    /^[[:space:]]*(topResumedActivity|mResumedActivity|ResumedActivity)[:=]/ {
      sub(/^[^:=]+[:=][[:space:]]*/, "")
      if ($1 !~ /^ActivityRecord[{]/ || $2!="u0" || $3!=target) bad=1
      seen=1
    }
    END {exit !(seen && !bad)}
  ' <<<"$state"
}
verify_home() {
  local current
  current=$(resolver) && [ "$current" = "$replacement" ] && resumed_home && owner_active
}

# A failed selection can still change the default. Never overwrite a newer
# user choice or roll back after an uninstall command might have reached the TV.
rollback_selection() {
  local current
  if owner_active && current=$(resolver); then
    [ "$current" != "$previous" ] || return 0
    if [ "$current" = "$replacement" ] && valid_home "$previous" &&
       select_home "$previous" && current=$(resolver) && [ "$current" = "$previous" ]; then
      note "Restored the previous default Home." >&2
      return 0
    fi
  fi
  note "Could not safely restore the previous default. Check Home in Android settings." >&2
}

owner_active || die "Restore requires the original TV user (0)."
features=$(sh_ pm list features 2>&1) && grep -Fxq 'feature:android.software.leanback' <<<"$features" ||
  die "Could not verify Android TV. No changes made."
packages=$(packages_for_owner) || die "Could not verify installed packages."
grep -Fxq "package:$PKG" <<<"$packages" || die "prettTV is not installed for user 0."
previous=$(resolver) || die "Could not read the current Home."
valid_home "$previous" || die "No unambiguous previous Home. Select a Home in Android settings first."
if [ "${1:-}" = --stock-home ]; then
  grep -Fxq "package:$stock" <<<"$packages" || die "Google TV Home is not installed."
  for package in "$stock" com.google.android.tungsten.setupwraith; do
    if grep -Fxq "package:$package" <<<"$packages"; then
      owner_active && reply=$(sh_ pm enable --user 0 "$package" 2>&1) &&
        [ "$reply" = "Package $package new state: enabled" ] || die "Could not enable $package."
      audit enable "$package" ""
    fi
  done
  replacement=$(resolver -p "$stock") || die "Could not resolve Google TV Home."
  [ "${replacement%%/*}" = "$stock" ] || die "Google TV Home is unavailable."
else
  candidates=$(sh_ cmd package query-activities --components --user 0 "${home[@]}" 2>&1) || die "Could not list Homes."
  replacement=
  while IFS= read -r candidate; do
    case "$candidate" in "$PKG/"*|android/*|*FallbackHome*|*ResolverActivity*|*ChooserActivity*) continue ;; esac
    valid_home "$candidate" || die "Unexpected Home list."
    if [ -z "$replacement" ] || [ "$candidate" = "$previous" ]; then replacement=$candidate; fi
  done <<<"$candidates"
fi
valid_home "$replacement" || die "No replacement Home. Enable one first or use ./restore.sh --stock-home."
grep -Fxq "package:${replacement%%/*}" <<<"$packages" || die "Replacement package unavailable."

owner_active && launch_home -n "$replacement" && resumed_home ||
  die "Replacement Home did not open. prettTV remains installed."
current=$(resolver) && { [ "$current" = "$previous" ] || [ "$current" = "$replacement" ]; } ||
  die "Default Home changed during verification. prettTV remains installed."
trap rollback_selection EXIT
owner_active && select_home "$replacement" && verify_home ||
  die "Home selection failed. prettTV remains installed."
launch_home && verify_home && sleep 2 && verify_home ||
  die "Replacement Home did not stay in front. prettTV remains installed."
trap - EXIT

reply=$(sh_ pm uninstall --user 0 "$PKG" 2>&1) && [ "$reply" = Success ] ||
  die "Uninstall was not confirmed. Check installed apps."
packages=$(packages_for_owner) && grep -Fxq "package:${replacement%%/*}" <<<"$packages" &&
  ! grep -Fxq "package:$PKG" <<<"$packages" || die "Could not verify removal. Check installed apps."
audit uninstall "$PKG" ""
say "Home restored to $replacement for user 0"
note "This does not reset DNS, re-enable other debloated apps, or change streaming accounts."
