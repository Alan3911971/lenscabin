# 读取脚本
with open('/opt/lenscabin-ai-publisher/scan_bind.py', 'r', encoding='utf-8') as f:
    content = f.read()

# 找到抖音切换扫码tab的代码，在后面加微博的
old = """        # 抖音：先切到"扫码登录"tab（默认可能显示验证码登录，等页面完全加载再点）
        if platform == '抖音':
            try:
                page.locator('text=扫码登录').first.click(timeout=5000)
                time.sleep(3)
                log.info('douyin switched to scan tab')
            except Exception as e:
                log.warning('douyin switch scan tab failed: %s', str(e)[:100])"""

new = """        # 抖音：先切到"扫码登录"tab（默认可能显示验证码登录，等页面完全加载再点）
        if platform == '抖音':
            try:
                page.locator('text=扫码登录').first.click(timeout=5000)
                time.sleep(3)
                log.info('douyin switched to scan tab')
            except Exception as e:
                log.warning('douyin switch scan tab failed: %s', str(e)[:100])
        # 微博：先切到"扫码登录"tab
        if platform == '微博':
            try:
                # 微博登录页默认是账号密码登录，需要点击二维码图标切到扫码
                qr_icon_selectors = [
                    'div[class*="qrcode" i]',
                    'span[class*="qr" i]',
                    'img[class*="qr" i]',
                    'text=扫码登录',
                ]
                for sel in qr_icon_selectors:
                    try:
                        loc = page.locator(sel).first
                        if loc.count() > 0 and loc.is_visible():
                            loc.click(timeout=3000)
                            time.sleep(3)
                            log.info('weibo switched to scan tab')
                            break
                    except Exception:
                        continue
            except Exception as e:
                log.warning('weibo switch scan tab failed: %s', str(e)[:100])"""

if old in content:
    content = content.replace(old, new)
    print("已添加微博切换扫码tab逻辑！")
else:
    print("未找到抖音切换代码位置")

# 写回文件
with open('/opt/lenscabin-ai-publisher/scan_bind.py', 'w', encoding='utf-8') as f:
    f.write(content)

print("完成！")
