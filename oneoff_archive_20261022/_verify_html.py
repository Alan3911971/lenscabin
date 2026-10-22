# -*- coding: utf-8 -*-
import io, sys
p = r'D:\workspace-java\lenscabin-platform\门店后台业务闭环缺陷全景.html'
s = io.open(p, encoding='utf-8').read()
print('bytes:', len(s.encode('utf-8')))
print('chain:', s.count('class="chain"'))
print('card:', s.count('class="card"'))
print('data-row:', s.count('data-row'))
print('badge:', s.count('badge'))
print('closed_html:', s.rstrip().endswith('</html>'))
print('title:', '门店后台业务闭环缺陷全景' in s)
