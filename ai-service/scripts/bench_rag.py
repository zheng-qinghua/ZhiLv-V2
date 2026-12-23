"""RAG 检索命中率:Hit Rate@4。

把「接了 Milvus」证成「检索真的有用」:为每道带标准答案的问题标注它该命中哪个块
(用 city + title 定位,标题在单个城市指南里唯一),然后走线上那条召回链
(app.rag.retrieve.retrieve,Top-4),看标准块有没有落进这 4 条里。

为什么用 (city, title) 而不是 chunk_id:retrieve() 回的是 {score, source, city, title, text},
chunk_id 是它在 MySQL 里的主键、没往外带(见 rag/store.fetch_chunks_by_ids —— id 当 key、
没进 value)。标题定位足够精确,而且人读得懂。

口径:
  Hit@4 = 标准块出现在 Top-4 里的问题数 / 总问题数
另附 MRR(标准块排第几的倒数均值)和逐题排名,排名比"中没中"更能看出检索质量。

前置:Milvus 在跑 + 已 ingest(./.venv/Scripts/python -m app.rag.ingest)。
用法: cd ai-service && ./.venv/Scripts/python scripts/bench_rag.py [--top-k 4] [--json x.json]
"""
from __future__ import annotations

import argparse
import json
import statistics
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

from app.rag.chunker import load_all_chunks
from app.rag.retrieve import retrieve

# (问题, 期望城市, 期望块标题)。标题就是指南里那级 ##/### 的原文,别改写 ——
# 匹配是精确比标题,改写就永远不中。问题用真实用户口吻,不贴着标题抄。
QUESTIONS: list[tuple[str, str, str]] = [
    # ---- 大理 ----
    ("大理古城始建于哪一年", "大理", "大理古城"),
    ("大理古城有什么好吃的", "大理", "古城美食"),
    ("洱海生态廊道全长多少公里", "大理", "洱海生态廊道"),
    ("洱海骑行有哪些推荐路段", "大理", "推荐骑行段"),
    ("双廊古镇有哪些值得去的地方", "大理", "双廊必去"),
    ("喜洲严家大院是什么建筑格局", "大理", "喜洲亮点"),
    ("苍山有多少峰多少溪", "大理", "苍山"),
    ("苍山洗马潭索道怎么玩", "大理", "苍山玩法"),
    ("崇圣寺三塔的主塔有多高", "大理", "崇圣寺三塔"),
    ("大理三天经典行程怎么安排", "大理", "3天经典行程"),
    ("去大理住哪里、大概什么价位", "大理", "住宿推荐"),
    ("大理机场到古城怎么走", "大理", "交通信息"),
    # ---- 成都 ----
    ("成都大熊猫基地几点去最好", "成都", "参观建议"),
    ("宽窄巷子有什么特色", "成都", "巷子特色"),
    ("锦里古街有什么可以体验的", "成都", "锦里体验"),
    ("武侯祠的三绝碑是什么", "成都", "看点"),
    ("都江堰有哪些核心看点", "成都", "核心看点"),
    ("青城山前山推荐路线", "成都", "前山推荐路线"),
    ("成都有哪些必吃的菜品", "成都", "必吃菜品"),
    ("成都有哪些特色小吃推荐", "成都", "小吃推荐"),
    ("成都五天深度行程怎么安排", "成都", "5天深度行程"),
    ("成都人民公园有什么好玩的", "成都", "体验老成都"),
    # ---- 西安 ----
    ("兵马俑三个坑有什么区别", "西安", "参观指南"),
    ("西安城墙怎么游览最好", "西安", "城墙看点"),
    ("大雁塔音乐喷泉表演时间", "西安", "游览贴士"),
    ("回民街必吃的美食有哪些", "西安", "必吃美食"),
    ("陕西历史博物馆的镇馆之宝有哪些", "西安", "镇馆之宝"),
    ("大唐不夜城有什么亮点", "西安", "亮点"),
    ("华清宫有哪些看点", "西安", "看点"),
    ("西安四天深度行程怎么安排", "西安", "4天深度行程"),
]


def _check_ground_truth() -> list[str]:
    """标准答案本身要在库里存在且唯一,否则量的不是检索质量而是标注错误。"""
    known = {(c["city"], c["title"]) for c in load_all_chunks()}
    bad = []
    for q, city, title in QUESTIONS:
        if (city, title) not in known:
            bad.append(f"  标注里没有这个块:{city}/{title}(问题:{q})")
    return bad


def main() -> None:
    try:
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    except Exception:
        pass

    ap = argparse.ArgumentParser()
    ap.add_argument("--top-k", type=int, default=4)
    ap.add_argument("--json", default="")
    args = ap.parse_args()

    bad = _check_ground_truth()
    if bad:
        print("标准答案有错,先修标注:")
        print("\n".join(bad))
        sys.exit(1)

    rows: list[dict] = []
    hits = 0
    rr = 0.0
    for q, city, title in QUESTIONS:
        try:
            got = retrieve(q, args.top_k)
        except Exception as exc:
            got = []
            err = type(exc).__name__
        else:
            err = ""
        rank = next((i + 1 for i, h in enumerate(got)
                     if h.get("city") == city and h.get("title") == title), 0)
        if rank:
            hits += 1
            rr += 1.0 / rank
        rows.append({"q": q, "expect": f"{city}/{title}", "rank": rank, "err": err,
                     "top": [f"{h.get('city')}/{h.get('title')}" for h in got]})

    n = len(rows)
    print("=" * 78)
    print(f"RAG 检索命中率   Hit Rate@{args.top_k}   n={n}")
    print("=" * 78)
    print(f"  {'问题':<26}{'标准块':<16}{'命中排名':>8}   实际 Top-{args.top_k}")
    for r in rows:
        mark = f"#{r['rank']}" if r["rank"] else ("✗" + (f" {r['err']}" if r["err"] else ""))
        exp = r["expect"].split("/")[-1]
        print(f"  {r['q'][:24]:<26}{exp:<16}{mark:>8}   {', '.join(r['top'])[:40]}")

    print(f"\n  {'Hit Rate@%d' % args.top_k:<14}{hits}/{n} = {hits / n:.1%}")
    print(f"  {'MRR':<14}{rr / n:.3f}   (标准块排名的倒数均值;越接近 1 越靠前)")
    top1 = sum(1 for r in rows if r["rank"] == 1)
    print(f"  {'Top-1 命中':<14}{top1}/{n} = {top1 / n:.1%}")

    if args.json:
        Path(args.json).write_text(json.dumps(
            {"top_k": args.top_k, "n": n, "hit_rate": hits / n, "mrr": rr / n,
             "rows": rows}, ensure_ascii=False, indent=2), encoding="utf-8")
        print(f"  结果已写入 {args.json}")


if __name__ == "__main__":
    main()
