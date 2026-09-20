# -*- coding: utf-8 -*-
"""调试头条号上传页面"""
import os
import sys
import time

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

from agents.browser_utils import launch_browser

WORK_DIR = '/opt/lenscabin-ai-publisher/work'
UPLOAD_URL = 'https://mp.toutiao.com/profile_v4/index'

def debug_toutiao():
    pw, context, page = launch_browser('头条号', headless=False)
    
    try:
        print("打开头条号上传页面...")
        page.goto(UPLOAD_URL, wait_until='domcontentloaded', timeout=120000)
        time.sleep(10)
        
        # 截图
        screenshot_path = os.path.join(WORK_DIR, 'toutiao_debug_upload.png')
        page.screenshot(path=screenshot_path, full_page=True)
        print(f"截图已保存: {screenshot_path}")
        
        # 打印所有 input 元素
        inputs_info = page.evaluate("""() => {
            const all = [...document.querySelectorAll('input')];
            return all.map(el => ({
                type: el.type,
                accept: el.accept,
                name: el.name,
                id: el.id,
                className: el.className.substring(0, 50),
                visible: el.offsetParent !== null
            }));
        }""")
        
        print("\n=== 页面所有 input 元素 ===")
        for inp in inputs_info:
            print(f"  type={inp['type']} accept={inp['accept']} name={inp['name']} id={inp['id']} class={inp['className']} visible={inp['visible']}")
        
        # 打印所有按钮元素
        buttons_info = page.evaluate("""() => {
            const all = [...document.querySelectorAll('button, div, span, a')];
            return all
                .filter(el => {
                    const txt = (el.innerText || '').trim();
                    const rect = el.getBoundingClientRect();
                    return txt.length > 0 && txt.length < 20 && rect.width > 50 && rect.height > 30;
                })
                .map(el => ({
                    tag: el.tagName,
                    text: el.innerText.trim(),
                    x: Math.round(el.getBoundingClientRect().x),
                    y: Math.round(el.getBoundingClientRect().y),
                    width: Math.round(el.getBoundingClientRect().width),
                    height: Math.round(el.getBoundingClientRect().height),
                    className: el.className.substring(0, 50)
                }))
                .slice(-15); // 只打印最后15个
        }""")
        
        print("\n=== 页面按钮元素（最后15个） ===")
        for btn in buttons_info:
            print(f"  {btn['tag']} [{btn['text']}] x={btn['x']} y={btn['y']} w={btn['width']} h={btn['height']} class={btn['className']}")
        
    except Exception as e:
        print(f"错误: {e}")
        import traceback
        traceback.print_exc()
    finally:
        time.sleep(5)
        context.close()
        pw.stop()

if __name__ == '__main__':
    debug_toutiao()
