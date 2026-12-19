try:
    from PIL import Image
    print('PIL OK')
except Exception as e:
    print('NO PIL', e)
