# -*- coding: utf-8 -*-
"""导出每页 <style> 里所有按钮类规则的完整声明体（供人工精改）"""
import re, os, sys

ROOT = r"D:\workspace-java\lenscabin-platform\_design"
BTN_SEL = re.compile(r'\.btn[A-Za-z0-9_-]*|\bbutton\b|input\[type=[\'"]?submit|'
                     r'checkout-btn|place-order-btn|login-btn|tryon-btn|add-cart-btn|buy-now-btn|'
                     r'filter-trigger|filter-btn|tab-btn|cta-btn|try-btn|ts-tab|login-tab|'
                     r'add-btn|product-tryon-btn|option-btn|pv-btn|zy-btn|cart-btn')
RULE = re.compile(r'([^{}]+)\{([^{}]*)\}', re.S)


def main():
    pages = sys.argv[1:]
    for p in pages:
        src = open(os.path.join(ROOT, p + '.html'), encoding='utf-8', errors='replace').read()
        styles = re.findall(r'<style[^>]*>(.*?)</style>', src, re.S | re.I)
        buf = []
        for st in styles:
            for m in RULE.finditer(st):
                sel = re.sub(r'\s+', ' ', m.group(1)).strip()
                if '@' in sel or not sel:
                    continue
                if not BTN_SEL.search(sel):
                    continue
                decls = [d.strip() for d in m.group(2).split(';') if d.strip()]
                keep = [d for d in decls if re.match(
                    r'(border|font-weight|letter-spacing|transition|cursor|box-shadow|background|color|font-size|padding|height)', d)]
                if not keep:
                    continue
                buf.append((sel, keep))
        print('#' * 100)
        print('### %s.html  (%d 条按钮规则)' % (p, len(buf)))
        print('#' * 100)
        for sel, keep in buf:
            print('  ' + sel + ' {')
            for d in keep:
                print('      ' + d + ';')
            print('  }')
        print()


if __name__ == '__main__':
    main()
