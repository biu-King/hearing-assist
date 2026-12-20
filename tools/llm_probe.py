"""大模型接入检查 / 一键切换（跨平台核心逻辑）。

Windows 下由 tools/llm-switch.bat 调用；也可直接运行：
    python tools/llm_probe.py check
    python tools/llm_probe.py qianfan
    python tools/llm_probe.py deepseek
    python tools/llm_probe.py qwen
    python tools/llm_probe.py glm

行为：
  1. 用真实请求探测当前配置的供应商与模型是否可用；
  2. 若当前供应商提供 /v2/models 清单接口（百度千帆），先列清单再逐个实测，
     直接给出「当前账号到底能用哪个模型」以及各模型响应耗时；
  3. 明确区分三类错误，避免用户在错误的方向上浪费时间：
       invalid_model    账号下没有该模型（模型名过期或未开通）
       account_overdue  账号欠费 / 额度耗尽（所有模型都会被拒）
       invalid_token    API Key 本身无效
  4. 探测通过时打印可直接复制执行的启动命令。

本脚本只读取环境变量与配置文件，不修改任何文件。
"""

from __future__ import annotations

import json
import os
import subprocess
import sys
import time
import urllib.error
import urllib.request

# 供应商预设：base-url 与推荐模型
PROVIDERS = {
    "qianfan": {
        "name": "百度千帆",
        "base_url": "https://qianfan.baidubce.com/v2/chat/completions",
        "models": ["ernie-5.5-flash-preview", "ernie-5.1", "ernie-speed-128k"],
    },
    "deepseek": {
        "name": "DeepSeek",
        "base_url": "https://api.deepseek.com/chat/completions",
        "models": ["deepseek-chat", "deepseek-reasoner"],
    },
    "qwen": {
        "name": "阿里通义千问",
        "base_url": "https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions",
        "models": ["qwen-plus", "qwen-turbo", "qwen-max"],
    },
    "glm": {
        "name": "智谱GLM",
        "base_url": "https://open.bigmodel.cn/api/paas/v4/chat/completions",
        "models": ["glm-4-flash", "glm-4-plus"],
    },
}

# 明显不是对话模型，排除掉，避免浪费探测次数
NON_CHAT = ("embedding", "bge-", "unlimited-ocr", "unlimited-svg", "image", "ernie-light-dt", "wizshot")

# 错误码 → (中文说明, 处置建议)
ERROR_HINTS = {
    "invalid_model": (
        "该账号下没有这个模型——模型名可能已下线或未开通。",
        "调用 GET /v2/models 列出账号可见模型，或到千帆控制台开通该模型后重试。",
    ),
    "account_overdue": (
        "账号欠费或额度已耗尽——所有模型都会被拒绝，与模型名无关。",
        "到千帆控制台充值或开通免费额度；额度恢复后无需改代码即可自动恢复。",
    ),
    "invalid_token": (
        "API Key 无效或已过期。",
        "检查 Key 是否复制完整、是否已被禁用。",
    ),
    "invalid_api_key": (
        "API Key 无效。",
        "检查 Key 是否复制完整、是否已被禁用。",
    ),
    "authentication_error": (
        "鉴权失败——该 Key 在当前供应商下无效。",
        "每个供应商的 Key 互不通用，请确认 Key 与端点属于同一供应商。",
    ),
    "cluster_rate_limit_exceeded": (
        "触发限流。",
        "稍后重试，或换一个负载较低的模型。",
    ),
    "429": ("调用频率或额度受限。", "稍后重试，或降低并发。"),
    "401": ("鉴权失败。", "检查 API Key 与模型权限。"),
    "403": ("无权访问。", "检查账号权限与模型授权。"),
}

# 从 application.yml 里读到的默认值（用于 check 模式）
DEFAULT_BASE_URL = "https://qianfan.baidubce.com/v2/chat/completions"
DEFAULT_MODEL = "ernie-5.5-flash-preview"


def log(msg: str = "") -> None:
    print(msg)


def post_json(url: str, payload: dict, api_key: str, timeout: int = 40) -> tuple[int, dict]:
    """发起一次 POST，返回 (HTTP 状态码, 解析后的 JSON 或空字典)。"""
    data = json.dumps(payload).encode("utf-8")
    req = urllib.request.Request(
        url,
        data=data,
        headers={
            "Content-Type": "application/json",
            "Authorization": f"Bearer {api_key}",
        },
        method="POST",
    )
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            body = resp.read().decode("utf-8", errors="replace")
            try:
                return resp.status, json.loads(body)
            except json.JSONDecodeError:
                return resp.status, {}
    except urllib.error.HTTPError as e:
        body = e.read().decode("utf-8", errors="replace")
        try:
            return e.code, json.loads(body)
        except json.JSONDecodeError:
            return e.code, {}
    except Exception as exc:  # 网络层异常
        return 0, {"_exception": str(exc)}


def get_json(url: str, api_key: str, timeout: int = 30) -> tuple[int, dict]:
    """发起一次 GET，返回 (HTTP 状态码, 解析后的 JSON 或空字典)。"""
    req = urllib.request.Request(url, headers={"Authorization": f"Bearer {api_key}"}, method="GET")
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            body = resp.read().decode("utf-8", errors="replace")
            try:
                return resp.status, json.loads(body)
            except json.JSONDecodeError:
                return resp.status, {}
    except urllib.error.HTTPError as e:
        return e.code, {}
    except Exception as exc:
        return 0, {"_exception": str(exc)}


def extract_error(payload: dict, status: int) -> tuple[str, str]:
    """从响应体里取出 (错误码, 错误信息)。"""
    if "_exception" in payload:
        return "CONNECT_FAILED", str(payload["_exception"])
    err = payload.get("error") if isinstance(payload, dict) else None
    if isinstance(err, dict):
        code = str(err.get("code") or status)
        msg = str(err.get("message") or "")
        return code, msg
    return str(status), ""


def probe_chat(base_url: str, model: str, api_key: str) -> tuple[bool, str, str, int]:
    """实测一次最小对话。返回 (是否可用, 错误码, 说明, 耗时毫秒)。"""
    payload = {
        "model": model,
        "max_tokens": 8,
        "messages": [{"role": "user", "content": "你好"}],
    }
    t0 = time.time()
    status, resp = post_json(base_url, payload, api_key)
    cost = int((time.time() - t0) * 1000)
    if status == 200:
        choices = resp.get("choices") if isinstance(resp, dict) else None
        if choices:
            content = (choices[0].get("message") or {}).get("content") or ""
            if content.strip():
                return True, "OK", "可正常调用", cost
            return False, "EMPTY_CONTENT", "返回内容为空", cost
        return False, "BAD_RESPONSE", "响应格式异常", cost
    code, msg = extract_error(resp, status)
    note = msg if msg else ERROR_HINTS.get(code, ("", ""))[0]
    return False, code, note, cost


def models_endpoint(base_url: str) -> str:
    """从对话端点推导模型清单端点。"""
    base = (base_url or "").strip()
    if "/chat/completions" in base:
        return base.replace("/chat/completions", "/models")
    if not base:
        return DEFAULT_BASE_URL.replace("/chat/completions", "/models")
    return base + ("/models" if base.endswith("/") else "/models")


def list_models(base_url: str, api_key: str) -> tuple[list[str], str]:
    """列出账号可见的模型。

    返回 (模型列表, 失败原因)。失败原因非空表示清单本身没拉到——
    这与「账号确实没有模型」是两回事：前者多为限流或网络抖动，重试即可；
    后者要去控制台开通模型。早期版本这里直接返回空列表，
    会把一次 429 限流误报成「账号下没有任何可用模型」，白白浪费时间。
    """
    status, resp = get_json(models_endpoint(base_url), api_key)
    if status != 200:
        snippet = ""
        if isinstance(resp, dict):
            snippet = json.dumps(resp, ensure_ascii=False)[:200]
        return [], f"清单接口返回 HTTP {status}：{snippet or '(空响应体)'}"
    data = resp.get("data") if isinstance(resp, dict) else None
    if not isinstance(data, list):
        return [], "清单接口响应中没有 data 数组"
    models = [m.get("id") for m in data if isinstance(m, dict) and m.get("id")]
    if not models:
        return [], "清单接口返回成功，但 data 数组内没有模型标识"
    return models, ""


def report(code: str, message: str) -> None:
    """统一打印错误结论。"""
    head, action = ERROR_HINTS.get(code, (None, None))
    log()
    log(f"  [x] 探测失败：{code}")
    if head:
        log(f"      {head}")
    if message:
        log(f"      上游信息：{message}")
    if action:
        log(f"      建议：{action}")
    log()


def print_startup_hint(base_url: str, model: str, api_key: str) -> None:
    log("  [OK] 探测通过。现在可以用下面的命令启动系统：")
    log()
    log(f"     set LLM_API_KEY={api_key}")
    log(f"     set LLM_BASE_URL={base_url}")
    log(f"     set LLM_MODEL={model}")
    log("     cd hearing-assist-backend-system")
    log("     mvn -q package")
    log("     java -jar target\\hearing-assist-backend-0.0.1-SNAPSHOT.jar")
    log()
    log("  提示：这三个变量也可以写进系统环境变量，之后直接启动即可。")
    log("  （系统已内置同名配置项，LLM_API_KEY / LLM_BASE_URL / LLM_MODEL）")


def run_check(base_url: str, model: str, api_key: str, deep: bool) -> int:
    """探测当前配置。deep=True 时列清单并逐个实测。"""
    log()
    log(f"  供应商：{PROVIDERS.get(current_provider(base_url), {}).get('name', base_url)}")
    log(f"  端点　：{base_url}")
    log(f"  模型　：{model}")
    log()

    ok, code, msg, cost = probe_chat(base_url, model, api_key)
    if ok:
        log(f"  [OK] 当前模型可用，耗时 {cost} ms")
        log()
        print_startup_hint(base_url, model, api_key)
        return 0

    report(code, msg)

    # 当前模型不可用时，尝试列清单找替代模型——这是最省时间的恢复路径
    if deep or code in ("invalid_model", "account_overdue"):
        listed, list_err = list_models(base_url, api_key)
        if list_err:
            log()
            log(f"  [x] 模型清单拉取失败：{list_err}")
            log("      清单没拉到不等于账号没有模型——这多半是限流或网络问题，稍后重试即可。")
            log()
            return 1
        if listed:
            candidates = [m for m in listed if not any(k in m.lower() for k in NON_CHAT)]
            log(f"  账号可见模型 {len(listed)} 个，其中对话类 {len(candidates)} 个，开始逐个实测：")
            log()
            usable = []
            for m in candidates[:12]:
                m_ok, m_code, m_msg, m_cost = probe_chat(base_url, m, api_key)
                mark = "[OK]  " if m_ok else "[FAIL]"
                note = f"{m_cost} ms" if m_ok else f"{m_code} {m_msg}".strip()
                log(f"    {mark} {m:<32} {note}")
                if m_ok:
                    usable.append((m, m_cost))
                elif m_code in ("account_overdue", "invalid_token", "invalid_api_key", "401", "403"):
                    log()
                    log("  账号级错误，所有模型都会被拒，停止探测。")
                    break
            log()
            if usable:
                usable.sort(key=lambda x: x[1])
                best = usable[0][0]
                log(f"  [OK] 找到可用模型：{best}（最快 {usable[0][1]} ms）")
                log()
                print_startup_hint(base_url, best, api_key)
                return 0
            log("  [!] 账号可见的模型中没有可用项——问题在账号（欠费/额度/权限），不是模型名。")
            log()
    return 1

def current_provider(base_url: str) -> str:
    """按 base-url 反查供应商键。"""
    for key, cfg in PROVIDERS.items():
        if cfg["base_url"].split("/v2")[0] == base_url.split("/v2")[0] or (
            "qianfan" in base_url and key == "qianfan"
        ):
            return key
    return ""


def resolve_config(mode: str) -> tuple[str, str, str]:
    """解析出 (base_url, model, api_key)。优先级：环境变量 > 预设 > 默认。"""
    env_key = os.environ.get("LLM_API_KEY", "").strip()
    env_url = os.environ.get("LLM_BASE_URL", "").strip()
    env_model = os.environ.get("LLM_MODEL", "").strip()

    if mode in ("check", ""):
        base_url = env_url or DEFAULT_BASE_URL
        model = env_model or DEFAULT_MODEL
        provider_name = current_provider(base_url)
        if provider_name and not env_model:
            model = PROVIDERS[provider_name]["models"][0]
    else:
        cfg = PROVIDERS.get(mode)
        if not cfg:
            print(f"未知模式：{mode}；可选：check / {' / '.join(PROVIDERS)}")
            sys.exit(2)
        base_url = env_url or cfg["base_url"]
        model = env_model or cfg["models"][0]

    api_key = env_key
    if not api_key:
        api_key = read_key_from_config() or ""
    return base_url, model, api_key


def read_key_from_config() -> str:
    """从 application.yml 里读取默认 api-key（仅用于 check 模式的探测）。"""
    here = os.path.dirname(os.path.abspath(__file__))
    yml = os.path.join(here, "..", "hearing-assist-backend-system", "src", "main", "resources", "application.yml")
    try:
        with open(yml, "r", encoding="utf-8") as fh:
            for line in fh:
                if "api-key:" in line and "BAIDU_LLM_API_KEY" in line:
                    start = line.index("${BAIDU_LLM_API_KEY:") + len("${BAIDU_LLM_API_KEY:")
                    end = line.index("}", start)
                    return line[start:end].strip()
    except OSError:
        pass
    return ""


def interactive() -> str:
    """交互式选择供应商。"""
    log()
    log("  大模型接入检查 / 切换")
    log("  ----------------------------------------")
    keys = list(PROVIDERS.items())
    for i, (key, cfg) in enumerate(keys, start=1):
        log(f"  [{i}] {cfg['name']}")
    log(f"  [{len(keys) + 1}] 深度检查当前配置（列清单并逐个实测）")
    log(f"  [0] 仅用当前配置探测一次")
    log()
    choice = input("  请选择：").strip()
    if choice == "0":
        return "check"
    if choice == str(len(keys) + 1):
        return "check"
    try:
        idx = int(choice)
    except ValueError:
        return "check"
    if 1 <= idx <= len(keys):
        return keys[idx - 1][0]
    return "check"


def main() -> int:
    mode = sys.argv[1].strip().lower() if len(sys.argv) > 1 else ""
    if not mode:
        mode = interactive()
    if mode not in PROVIDERS and mode != "check":
        print(f"未知模式：{mode}；可选：check / {' / '.join(PROVIDERS)}")
        return 2

    base_url, model, api_key = resolve_config(mode)

    if not api_key:
        log()
        log("  [!] 未找到 API Key。")
        log("      请先设置环境变量 LLM_API_KEY，或运行：")
        log("          set LLM_API_KEY=sk-xxxxxxxx")
        log("      再重新执行本脚本。")
        log()
        return 3

    deep = mode == "check" and len(sys.argv) > 2 and sys.argv[2] == "--deep"
    if mode == "check" and len(sys.argv) == 1:
        deep = True

    return run_check(base_url, model, api_key, deep)


if __name__ == "__main__":
    try:
        sys.exit(main())
    except KeyboardInterrupt:
        print()
        sys.exit(130)
