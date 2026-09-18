import subprocess, glob, os
files = glob.glob('/opt/lenscabin/uploads/ai/videos/**/*.mp4', recursive=True)
files = [f for f in files if os.path.getmtime(f) > 1739550000]
files = sorted(files, key=os.path.getmtime, reverse=True)[:5]
print('videos:', len(files))
for f in files:
    print('FILE:', f)
    r = subprocess.run(['ffprobe','-v','error','-show_entries','stream=codec_type,codec_name','-of','csv=p=0',f], capture_output=True, text=True)
    print(' ', r.stdout.strip() or r.stderr.strip()[:120])
