import importlib
for m in ['cv2', 'PIL', 'ffmpeg', 'imageio', 'moviepy']:
    try:
        mod = importlib.import_module(m)
        print(m, 'OK', getattr(mod, '__version__', ''))
    except Exception as e:
        print(m, 'NO', str(e)[:60])
