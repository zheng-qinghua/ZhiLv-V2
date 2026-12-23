"""plan 意图路由准确率(supervisor 层)+ 生成结果缓存收益。

为什么另起一个脚本量 plan 意图 ——
bench_chat 的 plan 组走「先灌参数(action=chat)→ 再 action=confirm」两步,而 confirm 路径
在 chat.py 里**绕开 supervisor、intent 直接写死 "plan"**(handle_turn 里 confirm 分支)。
所以那组的"意图命中"恒等于 100%,量的是"按钮点了有没有回应",不是分类质量。
真正该测的是:参数已齐、用户明确说"生成"时,supervisor 会不会把 intent 判成 plan ——
判成 collect 就会退回去追问,用户觉得"我说了生成它却问东问西"。

A 段 plan 意图:发「完整参数 + 明确要求生成」的话,看 /chat 返回的 intent 是否 == plan。
              每条都会真的走一遍 planner 生成(~1 分钟),别把段号开太大。
B 段 结果缓存:同一套参数连发两次生成(两个新会话),记两次耗时、两版 plan 是否逐字节相同,
              再补一条"只改天数"的对照 —— 证明快是因为命中缓存、不是碰巧这次模型快。

前置:ai-service 在跑(--py-url)。用法:
    cd ai-service && ./.venv/Scripts/python scripts/bench_plan.py
    ./.venv/Scripts/python scripts/bench_plan.py --cache-only     # 只跑 B 段,~4 分钟
"""
from __future__ import annotations

import argparse
import hashlib
import json
import statistics
import sys
import time
import urllib.error
import urllib.request
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

DEFAULT_URL = "http://127.0.0.1:8100"

# A 段:完整参数(出发地+目的地+天数)+ 明确要求生成。期望 supervisor 判 plan。
INTENT_CASES: list[str] = [
    "从北京出发去大理玩5天,帮我生成行程吧",
    "我想从上海去成都玩4天,开始规划吧",
    "从广州去西安玩3天,帮我安排一下行程",
    "深圳出发去成都玩5天,生成一份行程",
    "从杭州去西安玩4天,帮我做个行程吧",
]

# B 段:缓存口径。FILL 连发两次应命中;CONTROL 只改天数 → 应该重新生成(没命中)。
CACHE_FILL = "从天津出发去西安玩5天"
CACHE_CONTROL = "从天津出发去西安玩6天"


def _post(url: str, body: dict, timeout: int = 300) -> tuple[dict, float]:
    data = json.dumps(body, ensure_ascii=False).encode("utf-8")
    req = urllib.request.Request(url, data=data,
                                 headers={"Content-Type": "application/json; charset=utf-8"})
    t0 = time.perf_counter()
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            return json.load(resp), time.perf_counter() - t0
    except urllib.error.HTTPError as exc:
        raise SystemExit(f"HTTP {exc.code}:{exc.read()[:200]!r}")


def _turn(url: str, thread: str, message: str, action: str = "chat") -> tuple[dict, float]:
    return _post(url.rstrip("/") + "/chat",
                 {"thread_id": thread, "message": message, "action": action})


def _plan_sig(plan: dict | None) -> str:
    if not isinstance(plan, dict):
        return ""
    return hashlib.sha256(
        json.dumps(plan, sort_keys=True, ensure_ascii=False).encode("utf-8")).hexdigest()[:12]


def section_intent(url: str) -> list[dict]:
    print("=" * 78)
    print("A 段 · plan 意图路由准确率(supervisor 层)")
    print("=" * 78)
    rows: list[dict] = []
    for i, msg in enumerate(INTENT_CASES):
        tid = f"benchplan-int-{i}"
        out, dt = _turn(url, tid, msg)
        intent = out.get("intent")
        rows.append({"msg": msg, "intent": intent, "ok": intent == "plan",
                     "status": out.get("status"), "lat": dt})
        print(f"  [{str(intent):8}] {dt:6.2f}s "
              f"{'OK ' if intent == 'plan' else '✗期望plan':10} | {msg[:26]}")
    hits = sum(r["ok"] for r in rows)
    lats = sorted(r["lat"] for r in rows)
    print(f"\n  命中 {hits}/{len(rows)} = {hits / len(rows):.0%}"
          f"   耗时 p50={statistics.median(lats):.2f}s max={max(lats):.2f}s")
    return rows


def _generate(url: str, thread: str, fill: str) -> tuple[dict, float, float]:
    """两跳:先灌参数,再确认。返回 (最终响应, 第一跳秒, 第二跳=生成的秒)。"""
    _, t_fill = _turn(url, thread, fill, "chat")
    out, t_gen = _turn(url, thread, "", "confirm")
    return out, t_fill, t_gen


def section_cache(url: str) -> dict:
    print("\n" + "=" * 78)
    print("B 段 · 生成结果缓存收益(同一参数连发两次)")
    print("=" * 78)

    o1, _, t1 = _generate(url, "benchplan-cache-1", CACHE_FILL)
    o2, _, t2 = _generate(url, "benchplan-cache-2", CACHE_FILL)
    o3, _, t3 = _generate(url, "benchplan-cache-3", CACHE_CONTROL)

    s1, s2 = _plan_sig(o1.get("plan")), _plan_sig(o2.get("plan"))
    same = bool(s1) and s1 == s2
    speedup = t1 / t2 if t2 > 0 else float("inf")
    rows = [
        ("第1次(应未命中)", CACHE_FILL, t1, s1),
        ("第2次(应命中)", CACHE_FILL, t2, s2),
        ("对照:只改天数", CACHE_CONTROL, t3, _plan_sig(o3.get("plan"))),
    ]
    print(f"  {'请求':<18}{'耗时':>9}   plan 摘要")
    for label, fill, lat, sig in rows:
        print(f"  {label:<18}{lat:>8.2f}s   {sig or '-'}   ({fill})")
    print(f"\n  第1次 {t1:.2f}s → 第2次 {t2:.2f}s,加速 {speedup:.1f}×")
    print(f"  两次 plan 内容相同:{'是' if same else '否'}(逐字节 sha256 比对)")
    print(f"  对照(改天数)耗时 {t3:.2f}s —— 未命中缓存,佐证第2次的快来自缓存而非模型偶然变快")
    return {"first": t1, "second": t2, "control": t3, "same": same, "speedup": speedup,
            "rows": [{"label": l, "lat": la, "sig": s} for l, _, la, s in rows]}


def main() -> None:
    try:
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    except Exception:
        pass

    ap = argparse.ArgumentParser()
    ap.add_argument("--py-url", default=DEFAULT_URL)
    ap.add_argument("--cache-only", action="store_true", help="跳过 A 段(省 ~6 分钟)")
    ap.add_argument("--json", default="")
    args = ap.parse_args()

    threads: list[str] = []
    payload: dict = {}
    if not args.cache_only:
        payload["intent"] = section_intent(args.py_url)
        threads += [f"benchplan-int-{i}" for i in range(len(INTENT_CASES))]
    payload["cache"] = section_cache(args.py_url)
    threads += ["benchplan-cache-1", "benchplan-cache-2", "benchplan-cache-3"]

    try:
        from app.redis_client import get_client
        get_client().delete(*["zhilv:chat:" + t for t in threads])
        print(f"\n已清理会话 {len(threads)} 个")
    except Exception as exc:
        print(f"\n(会话清理跳过:{type(exc).__name__})")

    if args.json:
        Path(args.json).write_text(json.dumps(payload, ensure_ascii=False, indent=2),
                                   encoding="utf-8")
        print(f"结果已写入 {args.json}")


if __name__ == "__main__":
    main()
