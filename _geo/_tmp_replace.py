# -*- coding: utf-8 -*-
import io
p = r'D:\workspace-java\lenscabin-platform\_geo\GEO配置模型窗口-UI设计稿.html'
s = io.open(p, encoding='utf-8').read()
s = s.replace('巡检模型商家可配置', '巡检模型可配置')
io.open(p, 'w', encoding='utf-8', newline='').write(s)
print('done, 模型商家 left:', s.count('模型商家'))
