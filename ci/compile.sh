#!/bin/bash
# Compiles until it's done or the job's time runs out. Exit 0: done. 124: out of time. Anything else: broken.
export SCRIPT_DIR=$(realpath "$(dirname "$0")/..")
source $SCRIPT_DIR/versions.sh
export PATH="$SCRIPT_DIR/depot_tools:$PATH"
cd "$SCRIPT_DIR/chromium/src" || exit 1
python3 $SCRIPT_DIR/ci/times.py || exit 1
cmp -s $SCRIPT_DIR/args.gn out/Default/args.gn || cp $SCRIPT_DIR/args.gn out/Default/args.gn
carried=0; [ -s out/Default/.siso_fs_state ] && { carried=1; python3 $SCRIPT_DIR/ci/mend.py || true; }
gn gen out/Default || exit 1
left=$(( JOB_START + ${BUDGET_MIN:-300} * 60 - $(date +%s) ))
echo "Compiling for up to $((left / 60)) minutes on $(nproc) processors"
touch /tmp/build.log
( while sleep 300; do
    echo "[$(date +%H:%M:%S)] $(tr '\r' '\n' < /tmp/build.log | grep -oE '^\[[0-9]+/[0-9]+\]' | tail -1) memory left $(free -m | awk '/Mem/{print $7}') MB, disk left $(df -h / | awk 'END{print $4}')"
done ) & watch=$!
# Stops early if a job that should carry on is starting over. The saved work is then left as it was.
rm -f /tmp/started-over
( sleep 720
  p=$(tr '\r' '\n' < /tmp/build.log | grep -oE '^\[[0-9]+/[0-9]+\]' | tail -1 | tr -d '[]')
  if [ $carried = 1 ] && [ -n "$p" ] && [ $(( ${p#*/} - ${p%/*} )) -gt ${MOST_LEFT:-75000} ]; then
      echo "Starting over: $p after 12 minutes"; touch /tmp/started-over; pkill -INT -x siso
  fi ) & guard=$!
timeout -s INT -k 300 $left autoninja -C out/Default -k 30 chrome_public_apk > /tmp/build.log 2>&1; rc=$?
kill $watch $guard 2>/dev/null
[ -f /tmp/started-over ] && exit 3
[ $rc -eq 137 ] && rc=124
if [ $rc -ne 0 ] && [ $rc -ne 124 ]; then
    tr '\r' '\n' < /tmp/build.log | grep -vE '^\[[0-9]+/[0-9]+\] ' | tail -200
    [ -f out/Default/siso_output ] && {
        echo "== siso_output"
        # The ad lists come with thousands of warnings, which would push out the error.
        grep -vE 'rule_stream.cc|^(@@|\|\||/|##|~)|^ *\^ *$|^ *$' out/Default/siso_output | cut -c1-600 | head -c 60000
    }
fi
tr '\r' '\n' < /tmp/build.log | tail -3 | cut -c1-300
exit $rc
