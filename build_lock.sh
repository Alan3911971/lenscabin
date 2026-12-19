#!/bin/bash
LOCK_FILE=/tmp/lenscabin_build.lock

case $1 in
  acquire)
    if [ -f $LOCK_FILE ]; then
      echo "LOCKED by $(cat $LOCK_FILE)"
      exit 1
    fi
    echo "$2" > $LOCK_FILE
    echo "LOCK ACQUIRED by $2"
    exit 0
    ;;
  release)
    rm -f $LOCK_FILE
    echo "LOCK RELEASED"
    exit 0
    ;;
  check)
    if [ -f $LOCK_FILE ]; then
      echo "LOCKED by $(cat $LOCK_FILE)"
      exit 1
    else
      echo "FREE"
      exit 0
    fi
    ;;
esac
