# Sourced only by run.sh, in its private scratch directory.
original=dev.zane.pretttv/fi.jommi.rivi.MainActivity
stock_home=com.google.android.apps.tv.launcherx/.home.HomeActivity
other=org.example.launcher/.Home
target=$other
if [ "$scenario" = stock ] || [ "$scenario" = enable_failed ]; then target=$stock_home; fi
home_args='-a android.intent.action.MAIN -c android.intent.category.HOME'

sleep() {
  [ "$1" -ge 2 ] || return 1
  echo waited >>calls
  case "$scenario" in
    crash_late) echo com.example.crashed/.Dialog >foreground ;;
    home_redirect) echo "$original" >foreground ;;
    switch_user) echo 10 >user ;;
    change_default) echo org.other.app/.NewChoice >default ;;
  esac
}

adb() {
  printf '%s\n' "$*" >>calls
  [ "$1" = -s ] && [ "$2" = SIMULATED ] && [ "$3" = shell ] || return 99
  shift 3
  case "$*" in
    'am get-current-user') printf '%s\r\n' "$(<user)" ;;
    'pm list features')
      if [ "$scenario" = non_tv ]; then echo feature:android.hardware.telephony
      else echo feature:android.software.leanback; fi ;;
    'pm list packages --user 0')
      printf 'package:%s\r\n' "${target%%/*}" com.google.android.tungsten.setupwraith
      if [ ! -e removed ] || [ "$scenario" = still_installed ]; then echo package:dev.zane.pretttv; fi ;;
    'pm enable --user 0 '*)
      printf 'Package %s new state: enabled\r\n' "$5"
      if [ "$scenario" = enable_failed ]; then return 1; fi ;;
    "cmd package query-activities --components --user 0 $home_args")
      printf '%s\r\n' "$original" com.android.settings/.FallbackHome android/.ResolverActivity
      case "$scenario" in
        no_home) return 0 ;;
        invalid_home) echo 'org.other/.Bad;unexpected'; return 0 ;;
      esac
      echo "$target"
      if [ "$scenario" = query_error ]; then return 1; fi ;;
    "cmd package resolve-activity --components --user 0 $home_args -p com.google.android.apps.tv.launcherx")
      echo "$stock_home" ;;
    "cmd package resolve-activity --components --user 0 $home_args")
      cat default ;;
    'cmd package set-home-activity --user 0 '*)
      echo "$6" >default
      if [ "$6" != "$original" ]; then
        case "$scenario" in
          wrong_default) echo "$original" >default ;;
          select_error) echo Success; return 1 ;;
          select_unknown) echo Failed; return 0 ;;
        esac
      fi
      echo Success ;;
    "am start -W --user 0 $home_args"|"am start -W --user 0 $home_args -n $target")
      echo "$target" >foreground
      case "$scenario" in
        changed_before_set) echo org.other.app/.NewChoice >default ;;
        timeout) echo 'Status: timeout'; return 0 ;;
        empty) return 0 ;;
        wrong_activity) echo 'Activity: android/.ResolverActivity' ;;
        error_text) echo 'Error: simulated failure' >&2 ;;
        unknown) echo 'Unexpected result' ;;
        implicit_error) if [ "$*" = "am start -W --user 0 $home_args" ]; then return 1; fi ;;
      esac
      printf 'Starting: Intent { act=android.intent.action.MAIN }\r\n'
      printf 'Warning: Activity not started, its current task has been brought to the front\r\n'
      printf 'Status: ok\r\nLaunchState: HOT\r\nActivity: %s\r\nWaitTime: 28\r\nComplete\r\n' "$target"
      if [ "$scenario" = launch_error ]; then return 1; fi ;;
    'dumpsys activity activities')
      echo "  Hist #0: ActivityRecord{deadbeef u0 $target t1}"
      case "$scenario" in
        no_resume) return 0 ;;
        partial_dump) echo 'DUMP TIMEOUT' ;;
        legacy) echo "  mResumedActivity: ActivityRecord{abc u0 $(<foreground) t1}"; return 0 ;;
        conflicting) echo '  mResumedActivity: ActivityRecord{bad u0 android/.ResolverActivity t3}' ;;
        profile) echo "topResumedActivity=ActivityRecord{abd u12 $target t1}"; return 0 ;;
      esac
      echo "    topResumedActivity=ActivityRecord{abc u0 $(<foreground) t1}"
      if [ "$scenario" = dump_error ]; then return 1; fi ;;
    'pm uninstall --user 0 dev.zane.pretttv')
      if [ "$scenario" = uninstall_error ]; then echo 'Failure [blocked]'; return 0; fi
      : >removed
      echo Success ;;
    'fail') echo partial; return 37 ;;
    'features') echo android.software.leanback ;;
    *) echo "Unexpected fake command: $*" >&2; return 99 ;;
  esac
}
