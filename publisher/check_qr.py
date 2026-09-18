from PIL import Image
import os
p='/opt/lenscabin/uploads/ai/qr/scan_视频号.png'
print('exists', os.path.exists(p))
if os.path.exists(p):
    im=Image.open(p)
    print('size', im.size)
import glob
print('states', open('/tmp/scan_bind/state_视频号').read() if os.path.exists('/tmp/scan_bind/state_视频号') else 'none')
