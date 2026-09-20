import io
entry = """
------------------------------------------------------------
【P91】2026-09-19 products.html 误粘 JS 到 </html> 后 + deploy 脚本缺 mv 步骤
【现象】打开 /merchant/products 商品列表，页面右侧内容区顶部明文泄露一整段 JS 代码（insertDescImage/bindDescPaste），商品列表不渲染；此前还伴随后台全站 CSS 500（bootstrap.min.css 500，merchant.css 404）。
【根因1-products.html】某段 JS（insertDescImage/insertDescHtml/bindDescPaste，766 行"插入图片"按钮 onclick 依赖它）在编辑时被误粘贴到了文件末尾 </html> 标签之后；浏览器解析时把这段 JS 当 HTML 裸文本挂在 BODY 下，挤掉了商品列表渲染。
【根因2-CSS 500】当前运行 jar 文件 zip 结构损坏（java.io.IOException: Zip 'Local File Header Record' not found at position 620902）——另一会话 scp 传输 jar 不完整或覆盖中重启，JVM 懒加载主类能起，读静态资源时崩。unzip -t 确认 At least one error detected。
【根因3-deploy】/opt/lenscabin/deploy_merchant.sh 只做 backup→stop→start，没有 mv mod-merchant.jar.new mod-merchant.jar 步骤；scp 上去的 .new 必须手动 mv 后再跑脚本，否则脚本用旧 jar 重启，部署看似成功实则没生效（mtime 不变）。
【修复】products.html：把 </html> 后的三段 JS 移回 </body> 前的 <script> 块内；mvn package → scp .new → ssh mv .new→.jar → bash deploy_merchant.sh；10.7s 启动，商品列表 15 条正常渲染，JS 泄露消失。
【代码位置】mod-merchant/src/main/resources/templates/merchant/products.html（1963-2025 行区域）
【教训】①Thymeleaf 模板编辑后必查 </html> 是否在文件末尾、其后无残留代码；②部署前先 unzip -t 验证 jar 完整性；③deploy_merchant.sh 缺 mv 是老坑，每次部署后必须 ls -la 确认 jar mtime 更新；④全站 CSS 500 先 unzip -t 查 jar 损坏，别在代码层找。
"""
with io.open(r'采坑日志.txt', 'a', encoding='utf-8') as f:
    f.write(entry)
print('P91 appended')
