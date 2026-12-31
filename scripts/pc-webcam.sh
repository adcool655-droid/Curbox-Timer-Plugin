#!/bin/sh
# Phone (USB) -> /dev/video10 virtual webcam. Reconnects after unplug/replug.
while true; do
  adb wait-for-device
  adb forward tcp:8080 tcp:8080
  ffmpeg -loglevel error -f mjpeg -i http://localhost:8080 -vf format=yuv420p -f v4l2 /dev/video10
  sleep 2
done
