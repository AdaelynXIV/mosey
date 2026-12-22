#!/bin/bash
# Compiles until it's done or the job's time runs out. Exit 0: done. 124: out of time. Anything else: broken.
export SCRIPT_DIR=$(realpath "$(dirname "$0")/..")
source $SCRIPT_DIR/versions.sh
export PATH="$SCRIPT_DIR/depot_tools:$PATH"
cd "$SCRIPT_DIR/chromium/src" || exit 1
python3 $SCRIPT_DIR/ci/times.py || exit 1
cmp -s $SCRIPT_DIR/args.gn out/Default/args.gn || cp $SCRIPT_DIR/args.gn out/Default/args.gn
gn gen out/Default || exit 1
left=$(( JOB_START + ${BUDGET_MIN:-300} * 60 - $(date +%s) ))
echo "Compiling for up to $((left / 60)) minutes on $(nproc) processors"
touch /tmp/build.log
( while sleep 300; do
    echo "[$(date +%H:%M:%S)] $(tr '\r' '\n' < /tmp/build.log | grep -oE '^\[[0-9]+/[0-9]+\]' | tail -1) memory left $(free -m | awk '/Mem/{print $7}') MB, disk left $(df -h / | awk 'END{print $4}')"
done ) & watch=$!
timeout -s INT -k 300 $left autoninja -C out/Default -k 30 chrome_public_apk > /tmp/build.log 2>&1; rc=$?
kill $watch 2>/dev/null
[ $rc -eq 137 ] && rc=124
if [ $rc -ne 0 ] && [ $rc -ne 124 ]; then
    tr '\r' '\n' < /tmp/build.log | grep -vE '^\[[0-9]+/[0-9]+\] ' | tail -200
    [ -f out/Default/siso_output ] && { echo "== siso_output"; tail -c 15000 out/Default/siso_output; }
fi
tr '\r' '\n' < /tmp/build.log | tail -3 | cut -c1-300
exit $rc
