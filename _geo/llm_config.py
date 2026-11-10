# -*- coding: utf-8 -*-
"""统一大模型配置（GEO 巡检探针 + 内容生成共用）

★ Key 只填一处：本文件同目录下的  llm_keys.json
  - 该文件不进 git（已在 .gitignore 中），避免密钥泄露
  - 支持三种来源，优先级从高到低：
      1) llm_keys.json           （推荐，四家集中管理）
      2) 环境变量                 （VOLC_API_KEY / DEEPSEEK_API_KEY / WENXIN_API_KEY / DASHSCOPE_API_KEY）
      3) 火山历史硬编码回退        （仅 doubao，保证存量 regenerate_steps.py 不受影响）

★ 四家模型接入点：
  doubao    豆包     火山 ark，OpenAI 兼容格式，直接 Bearer
  deepseek  DeepSeek OpenAI 兼容格式，直接 Bearer
  qwen      通义千问  阿里云 DashScope 兼容模式，OpenAI 兼容格式，直接 Bearer
  wenxin    文心一言  百度千帆，需先用 API_KEY + SECRET_KEY 换 access_token（本模块已封装）

新增模型只改 PROVIDERS，无需改调用方。
"""

import io
import json
import os

BASE_DIR = os.path.dirname(os.path.abspath(__file__))
KEYS_FILE = os.path.join(BASE_DIR, 'llm_keys.json')

# 火山（豆包）历史硬编码值 —— 仅作为回退，存量脚本不受影响
_FALLBACK_VOLC_KEY = 'f9044644-95c6-40a1-b21a-121bba49421a'

PROVIDERS = {
    'doubao': {
        'name': '豆包',
        'base_url': 'https://ark.cn-beijing.volces.com/api/v3/chat/completions',
        'model': 'doubao-1-5-pro-32k-250115',
        'env': 'VOLC_API_KEY',
        'style': 'openai',
    },
    'deepseek': {
        'name': 'DeepSeek',
        'base_url': 'https://api.deepseek.com/chat/completions',
        'model': 'deepseek-chat',
        'env': 'DEEPSEEK_API_KEY',
        'style': 'openai',
    },
    'qwen': {
        'name': '通义千问',
        'base_url': 'https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions',
        'model': 'qwen-plus',
        'env': 'DASHSCOPE_API_KEY',
        'style': 'openai',
    },
    'wenxin': {
        'name': '文心一言',
        'base_url': 'https://aip.baidubce.com/rpc/2.0/ai_custom/v1/wenxinworkshop/chat/ernie-4.0-8k',
        'model': 'ernie-4.0-8k',
        'env': 'WENXIN_API_KEY',
        'style': 'wenxin',
        'token_url': 'https://aip.baidubce.com/oauth/2.0/token',
    },
    'minimax': {
        # MiniMax（SaaS 后台 lc_saas_config 的 ai.omniroute.* 通道，实测返回 model=MiniMax-M2.7）
        # ★ 单一数据源在 SaaS 配置里，本处只填默认值；改配置请跑 sync_saas_llm.py 同步
        'name': 'MiniMax',
        'base_url': 'http://lingdie.com:20128/v1/chat/completions',
        # 用带 provider 前缀的非推理模型：无 <think> 段、直接出答案、不易超时
        # （high-availability 会路由到 M2.7 推理模型，详见 llm_keys.json 的 _warn_minimax_model）
        'model': 'minimax-cn/MiniMax-Text-01',
        'env': 'MINIMAX_API_KEY',
        'style': 'openai',
        'saas_keys': ('ai.omniroute.api_url', 'ai.omniroute.api_key', 'ai.omniroute.model'),
        # ★ 必须限输出长度：M2.7 带 <think> 推理段，不限量会一路生成到超时 → HTTP 504
        #   实测（2026-10-13）：不限 max_tokens → 504(29.9s)；150 → 200(5.0s)；512 → 200(25.1s)；1024 → 504
        # ★ 更大的坑：中转站给 minimax-cn/MiniMax-M2.7 的 poolSize=1，排队超 15s 就 504
        #   （原文：Request exceeded OmniRoute's local rate-limit execution expiration,
        #    legacy resilienceSettings.requestQueue.maxWaitMs=15000ms）
        #   → 该通道**不能并发**，GEO 批量巡检必须串行 + 限速，否则大面积 504
        'max_tokens': 512,
    },
    'zhiyun': {
        # 智云聚合网关（与 AI 试戴同源，见 HuoshanTryonService.ZY_API_URL）
        # ★ 2026-11-10 起 GEO 改用本通道：原 doubao（火山 ark）账号欠费停用且
        #   doubao-1-5-pro-32k-250115 已下线 → 400；原 minimax 中转站 key 失效 → 401
        # ★ 智云 key 当前只挂一个模型，模型名大小写固定为 Doubao-Seed-2.0-lite
        # ★ 必须关思考：实测不关 → 49.2s / completion 2252 token（reasoning 1360）；
        #   关掉 → 12.5s / 512 token（reasoning 0）。GEO 批量巡检按 1024 上限约 24s/问句
        'name': '智云豆包',
        'base_url': 'https://aigw.telecomjs.com/v1/chat/completions',
        'model': 'Doubao-Seed-2.0-lite',
        'env': 'ZHIYUN_API_KEY',
        'style': 'openai',
        'max_tokens': 1024,
        'extra_body': {'thinking': {'type': 'disabled'}},
    },
}

_KEYS_CACHE = None


def load_keys():
    """读取 llm_keys.json（带缓存，改文件后调用 reload_keys() 生效）"""
    global _KEYS_CACHE
    if _KEYS_CACHE is None:
        if os.path.exists(KEYS_FILE):
            try:
                _KEYS_CACHE = json.load(io.open(KEYS_FILE, encoding='utf-8'))
            except Exception:
                _KEYS_CACHE = {}
        else:
            _KEYS_CACHE = {}
    return _KEYS_CACHE


def reload_keys():
    global _KEYS_CACHE
    _KEYS_CACHE = None
    return load_keys()


def get_key(name):
    """取指定模型的密钥。wenxin 返回 dict(api_key, secret_key)，其余返回字符串"""
    if name not in PROVIDERS:
        return None
    v = load_keys().get(name)
    if v:
        return v
    env_v = os.environ.get(PROVIDERS[name]['env'])
    if env_v:
        return env_v
    if name == 'doubao':
        return _FALLBACK_VOLC_KEY
    return None


def has_key(name):
    """是否已配置可用密钥。文心需要 api_key+secret_key 双字段，其余只需 api_key"""
    if name not in PROVIDERS:
        return False
    v = get_key(name)
    if isinstance(v, dict):
        if PROVIDERS[name]['style'] == 'wenxin':
            return bool(v.get('api_key')) and bool(v.get('secret_key'))
        return bool(v.get('api_key') or v.get('key'))
    return bool(v)


def available_models():
    """返回已配置 Key 的模型列表"""
    return [k for k in PROVIDERS if has_key(k)]


def chat_sync_full(name, prompt, timeout=120, temperature=0.3, max_tokens=None):
    """统一对话入口（同步），返回 dict：{'text','usage','model'}。

    usage 为模型返回的 token 用量（prompt/completion/total），用于门店 token 池扣费。
    max_tokens 不传时取 PROVIDERS[name]['max_tokens']（若配置）——MiniMax 必须限制，
    否则 <think> 推理段会一路生成到上游网关超时（504）。
    未配 Key 抛 ValueError。
    """
    import urllib.request
    import urllib.parse
    import ssl

    if name not in PROVIDERS:
        raise ValueError('未知模型: %s' % name)
    if not has_key(name):
        raise ValueError('%s 未配置 Key（填 %s 的 %s 字段）'
                         % (PROVIDERS[name]['name'], KEYS_FILE, name))

    p = PROVIDERS[name]
    key = get_key(name)
    used_model = p['model']

    if p['style'] == 'wenxin':
        # 文心：先用 api_key + secret_key 换 access_token
        ak = key.get('api_key') if isinstance(key, dict) else key
        sk = key.get('secret_key') if isinstance(key, dict) else None
        if not sk:
            raise ValueError('文心一言需要 api_key + secret_key 两个字段')
        tq = urllib.parse.urlencode({
            'grant_type': 'client_credentials',
            'client_id': ak,
            'client_secret': sk,
        })
        req = urllib.request.Request(p['token_url'], data=tq.encode('utf-8'))
        with urllib.request.urlopen(req, timeout=30) as r:
            tj = json.loads(r.read().decode('utf-8'))
        token = tj.get('access_token')
        if not token:
            raise ValueError('文心 access_token 获取失败: %s' % tj)
        url = p['base_url'] + '?access_token=' + token
        body = {'messages': [{'role': 'user', 'content': prompt}], 'temperature': temperature}
        auth_key = ak          # 文心以 URL 上的 access_token 为准，header 不影响
    else:
        # 支持在 llm_keys.json 里用 {"api_key":"...","model":"ep-xxx","base_url":"..."}
        # 覆盖模型/接入点/地址（MiniMax 走 SaaS 配置的中转地址，靠这个字段覆盖）
        if isinstance(key, dict):
            ak = key.get('api_key') or key.get('key') or ''
            model = key.get('model') or p['model']
            url = key.get('base_url') or p['base_url']
        else:
            ak = key
            model = p['model']
            url = p['base_url']
        used_model = model
        body = {'model': model, 'messages': [{'role': 'user', 'content': prompt}],
                'temperature': temperature}
        # provider 附加请求参数（如智云豆包必须 thinking.disabled，否则 49s/2200token）
        if p.get('extra_body'):
            body.update(p['extra_body'])
        mt = max_tokens if max_tokens else p.get('max_tokens')
        if mt:
            body['max_tokens'] = mt
        auth_key = ak

    data = json.dumps(body, ensure_ascii=False).encode('utf-8')
    req = urllib.request.Request(url, data=data, headers={
        'Content-Type': 'application/json',
        'Authorization': 'Bearer ' + auth_key,
    })
    ctx = ssl.create_default_context()

    # 网关类错误（500/502/503/504）与偶发超时重试 2 次 —— 中转站实测会间歇性 504
    import time
    import urllib.error

    res = None
    last_err = None
    for attempt in range(3):
        try:
            with urllib.request.urlopen(req, timeout=timeout, context=ctx) as r:
                res = json.loads(r.read().decode('utf-8'))
            break
        except urllib.error.HTTPError as e:
            last_err = e
            if e.code in (500, 502, 503, 504) and attempt < 2:
                time.sleep(2 * (attempt + 1))
                continue
            raise
        except Exception as e:
            last_err = e
            if attempt < 2:
                time.sleep(2 * (attempt + 1))
                continue
            raise
    if res is None:
        raise last_err

    # token 用量归一（各家字段名不同）
    u = res.get('usage') or {}
    usage = {
        'prompt_tokens': u.get('prompt_tokens') or u.get('promptTokens') or 0,
        'completion_tokens': u.get('completion_tokens') or u.get('completionTokens') or 0,
        'total_tokens': u.get('total_tokens') or u.get('totalTokens') or 0,
    }
    out = {'text': None, 'usage': usage, 'model': res.get('model') or used_model}

    # 各家返回结构归一
    if 'result' in res and isinstance(res['result'], str):
        out['text'] = res['result']            # 文心
        return out
    if 'choices' in res and res['choices']:
        ch = res['choices'][0]
        if 'message' in ch and 'content' in ch['message']:
            out['text'] = ch['message']['content']
            return out
        if 'text' in ch:
            out['text'] = ch['text']
            return out
    raise RuntimeError('无法解析返回: %s' % json.dumps(res, ensure_ascii=False)[:300])


def chat_sync(name, prompt, timeout=120, temperature=0.3):
    """兼容旧调用方：只返回文本。需要 token 用量请改用 chat_sync_full()。"""
    return chat_sync_full(name, prompt, timeout=timeout, temperature=temperature)['text']


if __name__ == '__main__':
    print('Key 文件:', KEYS_FILE, '(存在)' if os.path.exists(KEYS_FILE) else '(缺失)')
    for k, v in PROVIDERS.items():
        print('  %-9s %-8s %s' % (k, v['name'], '已配置' if has_key(k) else '未配置'))
