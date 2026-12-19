# -*- coding: utf-8 -*-
"""重新生成 CP7D38558E 步骤3-5（正文/脚本/优化），修复步骤3空内容问题"""
import json, sys, time, urllib.request

API_URL = "https://ark.cn-beijing.volces.com/api/v3/chat/completions"
API_KEY = "f9044644-95c6-40a1-b21a-121bba49421a"
MODEL = "doubao-1-5-pro-32k-250115"

def chat(prompt, max_tokens=1500):
    body = json.dumps({
        "model": MODEL,
        "messages": [{"role": "user", "content": prompt}],
        "max_tokens": max_tokens,
        "temperature": 0.7,
    }).encode()
    req = urllib.request.Request(API_URL, data=body, headers={
        "Content-Type": "application/json",
        "Authorization": "Bearer " + API_KEY,
    })
    for attempt in range(3):
        try:
            with urllib.request.urlopen(req, timeout=90) as resp:
                data = json.loads(resp.read().decode())
            return data["choices"][0]["message"]["content"]
        except Exception as e:
            print(f"  调用失败({attempt+1}): {e}")
            time.sleep(10)
    raise RuntimeError("AI调用3次失败")

def clean(o):
    if not o: return ""
    import re
    c = re.sub(r"<think>[\s\S]*?</think>", "", o).strip()
    if c: return c
    m = re.search(r"<think>([\s\S]*?)</think>", o)
    if m: return m.group(1).strip()
    return ""

# 读取任务数据
import subprocess
def sql(q):
    r = subprocess.run(["mysql", "-ulenscabin_com", "-p${DB_PASSWORD:CHANGE_ME_SEE_SERVER}", "lenscabin_com", "-N", "-B", "-e", q],
                       capture_output=True, text=True)
    return r.stdout.strip()

user_input = sql("SELECT step1_input FROM lc_ai_content_pipeline WHERE task_id='CP7D38558E'")
step2 = sql("SELECT step2_output FROM lc_ai_content_pipeline WHERE task_id='CP7D38558E'")
selected = sql("SELECT selected_topic FROM lc_ai_content_pipeline WHERE task_id='CP7D38558E'")
# step1_input 是步骤1完整prompt，提取"产品需求："后的用户原始需求
if "产品需求：" in user_input:
    user_input = user_input.split("产品需求：", 1)[1].strip()
print("user_input:", user_input[:60])
print("selected:", (selected or '')[:60])

# 步骤3：正文创作
p3 = ("请根据以下标题和产品需求，创作一篇小红书种草文案，包含吸引人的开头、详细的产品介绍、使用场景、真实感受、互动引导和相关标签。"
      "文案要生动具体，有代入感。直接输出完整文案，不要提问，不要输出思考过程。注意：整体控制在400字以内，精炼有重点，不要凑字数。\n\n"
      f"产品需求：{user_input}\n\n"
      f"{('用户已选择这个选题，请围绕它创作：' + selected) if selected else '请从以下标题中选择最合适的一个进行创作'}\n\n"
      f"备选标题：\n{step2}")
print(">>> 生成步骤3 正文...")
s3 = chat(p3)
print("step3 raw len:", len(s3), "head:", s3[:80].replace('\n', ' '))

# 步骤4：视频脚本
p4 = ("请根据以下种草文案，生成一个60秒短视频拍摄脚本，包含分镜序号、时长、画面描述、台词/旁白、字幕、背景音乐建议、拍摄技巧。"
      "脚本要可直接用于拍摄，节奏紧凑有吸引力。直接输出完整脚本，不要提问，不要输出思考过程。注意：整体控制在400字以内，分镜精简为4-6个。\n\n"
      f"种草文案：\n{s3}")
print(">>> 生成步骤4 视频脚本...")
s4 = chat(p4)
print("step4 raw len:", len(s4))

# 步骤5：发布优化
p5 = ("请根据以下种草文案和短视频脚本，给出专业的发布优化建议，包括：1.最佳发布时间（分平台）；2.平台选择策略（小红书/抖音/视频号/公众号）；"
      "3.标签和话题建议；4.互动引导话术；5.封面图设计建议；6.投流建议。建议要具体可执行。直接输出优化建议，不要提问，不要输出思考过程。"
      "注意：整体控制在400字以内，每条建议精炼为1-2句。\n\n"
      f"种草文案：\n{s3}\n\n短视频脚本：\n{s4}")
print(">>> 生成步骤5 发布优化...")
s5 = chat(p5)
print("step5 raw len:", len(s5))

# 写回 DB（转义单引号）
def esc(x):
    return x.replace("\\", "\\\\").replace("'", "''")

upd = (f"UPDATE lc_ai_content_pipeline SET "
       f"step3_output='{esc(s3)}', step4_output='{esc(s4)}', step5_output='{esc(s5)}' "
       f"WHERE task_id='CP7D38558E'")
r = subprocess.run(["mysql", "-ulenscabin_com", "-p${DB_PASSWORD:CHANGE_ME_SEE_SERVER}", "lenscabin_com", "-e", upd],
                   capture_output=True, text=True)
print("UPDATE exit:", r.returncode, r.stderr[:200])
print("DONE")
