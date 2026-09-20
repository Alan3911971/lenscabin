# -*- coding: utf-8 -*-
"""调试小红书发布按钮"""
import os
import sys
import time

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

from agents.browser_utils import launch_browser
from playwright.sync_api import sync_playwright

WORK_DIR = '/opt/lenscabin-ai-publisher/work'
UPLOAD_URL = 'https://creator.xiaohongshu.com/publish/publish'

def debug_xhs():
    pw, context, page = launch_browser('小红书', headless=False)
    
    try:
        print("打开小红书上传页面...")
        page.goto(UPLOAD_URL, wait_until='domcontentloaded', timeout=120000)
        time.sleep(10)
        
        # 先上传一个视频
        video_path = '/opt/lenscabin/uploads/ai/videos/1/20260917/b9d4ffcaccee45e986d69b5feb09fab1.mp4'
        file_input = page.locator('input[type=file]').first
        file_input.set_input_files(video_path)
        print("视频已上传，等待60秒...")
        time.sleep(60)
        
        # 填标题
        title_input = page.locator('input[placeholder*="标题"], textarea[placeholder*="标题"]').first
        if title_input.count() > 0:
            title_input.fill('调试发布按钮')
            print("标题已填写")
        time.sleep(5)
        
        # 滚动到页面最底部
        page.evaluate("window.scrollTo(0, document.body.scrollHeight)")
        time.sleep(3)
        
        # 截图
        screenshot_path = os.path.join(WORK_DIR, 'xhs_debug_publish.png')
        page.screenshot(path=screenshot_path, full_page=True)
        print(f"截图已保存: {screenshot_path}")
        
        # 打印所有按钮元素
        buttons_info = page.evaluate("""() => {
            const all = [...document.querySelectorAll('button, div, span, a, input')];
            return all
                .filter(el => {
                    const txt = (el.innerText || el.value || '').trim();
                    const rect = el.getBoundingClientRect();
                    return rect.width > 50 && rect.height > 30 && rect.width < 500 && rect.height < 100;
                })
                .map(el => {
                    const style = window.getComputedStyle(el);
                    return {
                        tag: el.tagName,
                        text: (el.innerText || el.value || '').trim().substring(0, 20),
                        x: Math.round(el.getBoundingClientRect().x),
                        y: Math.round(el.getBoundingClientRect().y),
                        width: Math.round(el.getBoundingClientRect().width),
                        height: Math.round(el.getBoundingClientRect().height),
                        bgColor: style.backgroundColor,
                        color: style.color,
                        className: el.className.substring(0, 50)
                    };
                })
                .filter(el => el.text.length > 0)
                .filter(el => el.y > 1500); // 只打印y坐标大于1500的（最底部的）
        }""")
        
        print("\n=== 页面最底部按钮元素（y>1500） ===")
        for btn in buttons_info:
            print(f"  {btn['tag']} [{btn['text']}] x={btn['x']} y={btn['y']} w={btn['width']} h={btn['height']} bg={btn['bgColor']} class={btn['className']}")
        
    except Exception as e:
        print(f"错误: {e}")
        import traceback
        traceback.print_exc()
    finally:
        time.sleep(5)
        context.close()
        pw.stop()

if __name__ == '__main__':
    debug_xhs()
