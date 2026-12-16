#!/usr/bin/env bash
# Simulations only. In each child, adb and sleep are functions from fake.sh.
set -eu
here=$(cd "$(dirname "$0")" && pwd)
repo=$(cd "$here/../.." && pwd)
dir=$(mktemp -d "$here/.run.XXXXXX")
cleanup() {
  rm -f "$dir"/{fake.sh,restore.sh,user,default,foreground,removed,output,calls,adb/common.sh,results/audit.jsonl}
  rmdir "$dir"/{adb,results} "$dir"
}
trap cleanup EXIT
mkdir "$dir/adb" "$dir/results"
cp "$repo/restore.sh" "$here/fake.sh" "$dir/"
cp "$repo/adb/common.sh" "$dir/adb/"
cd "$dir"
export TV=SIMULATED TMPDIR="$dir"
# Fail before sourcing the production script if the fake didn't load.
guard='source ./fake.sh && [ "$(type -t adb)" = function ] && [ "$(type -t sleep)" = function ] || exit 97'
scenario=helpers bash -c "$guard"'
  source adb/common.sh
  if sh_ fail >/dev/null; then exit 1; else [ "$?" = 37 ] || exit 2; fi
  sh_ features | grep -q leanback || exit 3
  ! shopt -qo pipefail
' || { echo 'ADB status handling failed' >&2; exit 1; }

count=0
fail() {
  echo "FAILED $scenario: $*" >&2
  cat output calls >&2
  exit 1
}
run_case() {
  export scenario=$1
  expected=$2
  shift 2
  : >calls
  rm -f removed results/audit.jsonl
  echo 0 >user
  if [ "$scenario" = wrong_user ]; then echo 10 >user; fi
  original=dev.zane.pretttv/fi.jommi.rivi.MainActivity
  echo "$original" >default
  rc=0
  bash -c "$guard"'; source ./restore.sh' ./restore.sh "$@" >output 2>&1 || rc=$?
  [ "$rc" != 97 ] || fail 'fake not loaded'
  if [ "$expected" = ok ]; then
    [ "$rc" = 0 ] && [ -e removed ] && grep -q 'Home restored' output || fail 'did not finish'
    grep -q '"action":"uninstall"' results/audit.jsonl || fail 'audit missing'
    [ "$(<default)" = "$(<foreground)" ] || fail 'Home mismatch'
    if [ "$scenario" = stock ]; then
      [ "$(grep -c 'pm enable --user 0' calls)" = 2 ] || fail 'stock enable'
    fi
  else
    [ "$rc" != 0 ] && ! grep -q 'Home restored' output || fail 'false success'
    if [ "$expected" = blocked ]; then
      if grep -q 'uninstall' calls; then fail 'unsafe uninstall attempted'; fi
      case "$scenario" in
        changed_before_set) [ "$(<default)" = org.other.app/.NewChoice ] || fail 'overwrote new user choice' ;;
        switch_user|change_default) if grep -Fq "set-home-activity --user 0 $original" calls; then fail 'unsafe rollback'; fi ;;
        *) [ "$(<default)" = "$original" ] || fail 'previous Home not restored' ;;
      esac
    fi
  fi
  if [ "$expected" != blocked ]; then
    [ "$(grep -c 'uninstall' calls)" = 1 ] && grep -qx -- '-s SIMULATED shell pm uninstall --user 0 dev.zane.pretttv' calls || fail 'uninstall scope'
    awk '/^waited$/ {waited=1} /dumpsys activity activities/ && waited {verified=1} /uninstall/ && !verified {exit 1}' calls || fail 'no sustained check'
  fi
  count=$((count+1))
}
run_case success ok
run_case legacy ok
run_case stock ok --stock-home
run_case enable_failed blocked --stock-home
run_case bad_arg blocked --unknown
for test in wrong_user non_tv no_home invalid_home query_error launch_error empty timeout wrong_activity \
  error_text unknown no_resume profile conflicting dump_error partial_dump wrong_default select_error \
  select_unknown implicit_error crash_late home_redirect switch_user change_default changed_before_set; do
  run_case "$test" blocked
done
run_case uninstall_error unconfirmed
run_case still_installed unconfirmed
printf 'Passed %d isolated restore scenarios and ADB pipeline checks.\n' "$count"
