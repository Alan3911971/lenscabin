file = r'D:\workspace-java\lenscabin-platform\mod-merchant\src\main\resources\templates\merchant\layout.html'
with open(file, 'r', encoding='utf-8') as f:
    content = f.read()

old = '''    <!-- 前端监控系统 -->
    <script th:src="@{/static/js/monitor.js}" defer></script>'''
new = '''    <!-- 前端监控系统（临时禁用排查） -->
    <!-- <script th:src="@{/static/js/monitor.js}" defer></script> -->'''

content = content.replace(old, new)

with open(file, 'w', encoding='utf-8') as f:
    f.write(content)

print('Done')
