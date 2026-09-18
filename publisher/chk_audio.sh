find /opt/lenscabin/uploads/ai/videos -name "*.mp4" -mtime -2 2>/dev/null | head -6
echo ---
for f in $(find /opt/lenscabin/uploads/ai/videos -name "*.mp4" -mtime -2 2>/dev/null | head -3); do
  echo "FILE: $f"
  ffprobe -v error -show_entries stream=codec_type,codec_name -of csv=p=0 "$f" 2>&1 | head -3
done
