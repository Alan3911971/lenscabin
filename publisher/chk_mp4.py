import struct
with open(r'D:\workspace-java\lenscabin-platform\publisher\yesterday_video.mp4','rb') as f:
    data = f.read()  # 读前 200KB 足够
print('size:', len(data))
# 粗查音轨: 找 mp4a/aac/soun 标记
has_audio = b'mp4a' in data or b'.mp3' in data or b'aac' in data.lower() or b'soun' in data or b'enca' in data
print('audio_track_hint:', has_audio)
# 找 avc1/hvc1 (视频) 与 mp4a (音频) 的 trak 数量
print('mp4a count:', data.count(b'mp4a'))
print('avc1 count:', data.count(b'avc1'))
print('hvc1 count:', data.count(b'hvc1'))
