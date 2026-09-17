import struct

def read_mp4_dims(path):
    with open(path, "rb") as f:
        data = f.read()
    # 查找 tkhd box 后的宽高（track header 后半部有 width/height 16.16 fixed）
    idx = data.find(b"tkhd")
    if idx == -1:
        return None
    # tkhd 内容：version+flags(4) + creation(8) + modification(8) + trackId(4) + reserved(4) + duration(4) [+ reserved(8) if v1]
    # 简化：从 tkhd 结尾附近向后找 0x00010000 (1.0 fixed) 即 width
    chunk = data[idx:idx+200]
    # 在 chunk 中找宽高（以 0x0001 开头 4字节整数 或 16.16）
    for i in range(len(chunk) - 8):
        w_fixed = struct.unpack(">I", chunk[i:i+4])[0]
        h_fixed = struct.unpack(">I", chunk[i+4:i+8])[0]
        if 0 < (w_fixed >> 16) <= 4096 and 0 < (h_fixed >> 16) <= 4096 and (w_fixed & 0xFFFF) == 0 and (h_fixed & 0xFFFF) == 0:
            return (w_fixed >> 16, h_fixed >> 16)
    return None

dims = read_mp4_dims("/tmp/test_video.mp4")
print("video dims:", dims)
