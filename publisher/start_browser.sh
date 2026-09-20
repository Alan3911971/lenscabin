#!/bin/bash
export DISPLAY=:99
pkill -f chrome
sleep 2
nohup python3 /opt/lenscabin-ai-publisher/open_platform.py $1 > /tmp/open_platform.log 2>&1 &
sleep 20
tail -5 /tmp/open_platform.log
