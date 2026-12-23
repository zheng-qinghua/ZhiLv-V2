"""LangChain 回调:把每个 agent 节点、每次 LLM/工具调用写成结构化日志。

用法只是把 AgentLogHandler() 放进 invoke 的 config:
    graph.invoke(state, config={"callbacks": [AgentLogHandler()]})

LangGraph 会给每个节点触发 on_chain_start/end(metadata.langgraph_node),
节点内部新建的 LLM、工具调用会继承同一份回调 —— 所以 10 个 agent 一行都不用改。
"""
from __future__ import annotations

import queue
import time
from typing import Any

from langchain_core.callbacks import BaseCallbackHandler
from langchain_core.messages import BaseMessage

from app.logs import log_event, truncate

_REPLY_LIMIT = 1000
_PROMPT_LIMIT = 2000
_MAX_MESSAGES = 12

_OUTPUT_KEYS = (
    "intent", "status", "ready", "reply", "critique", "agent_trace",
    "revision_round", "low_budget", "min_budget", "params",
)
_INPUT_KEYS = ("new_message", "intent", "status", "revision_round", "params")

_NODE_LABELS = {
    "supervisor": "正在理解你的需求并抽取行程信息",
    "chitchat": "正在组织回复",
    "retriever": "正在检索目的地攻略",
    "weather": "正在查询目的地天气",
    "budget": "正在估算预算",
    "planner": "正在生成逐日行程",
    "critic": "正在检查行程质量",
    "reviser": "正在按你的要求调整行程",
}


class AgentLogHandler(BaseCallbackHandler):
    """不抛错:日志坏了也不能把对话带崩。"""

    raise_error = False

    def __init__(self) -> None:
        self._runs: dict[str, dict] = {}

    # ---------------- 节点 ----------------

    def on_chain_start(self, serialized, inputs, *, run_id, parent_run_id=None,
                       tags=None, metadata=None, **kwargs) -> None:
        node = (metadata or {}).get("langgraph_node")
        # 节点本体带 graph:step:N 标签;条件边函数(route)和内部 RunnableSequence
        # 会继承节点的 langgraph_node(seq:step:N),不滤掉就会多出一条同名假节点
        if not node or not any(str(t).startswith("graph:step:") for t in (tags or [])):
            return
        self._runs[str(run_id)] = {"kind": "agent", "node": node, "t0": time.perf_counter()}
        log_event("agent_start", node=node, input=_summ_input(inputs or {}))

    def on_chain_end(self, outputs, *, run_id, parent_run_id=None, **kwargs) -> None:
        run = self._runs.pop(str(run_id), None)
        if not run:
            return
        log_event("agent_end", node=run["node"], elapsed_ms=_elapsed(run),
                  output=_summ_output(outputs or {}))

    def on_chain_error(self, error, *, run_id, parent_run_id=None, **kwargs) -> None:
        run = self._runs.pop(str(run_id), None)
        if not run:
            return
        log_event("agent_error", level="error", node=run["node"], elapsed_ms=_elapsed(run),
                  error=f"{type(error).__name__}: {error}")

    # ---------------- LLM ----------------

    def on_chat_model_start(self, serialized, messages, *, run_id, parent_run_id=None,
                            tags=None, metadata=None, **kwargs) -> None:
        node = (metadata or {}).get("langgraph_node")
        self._runs[str(run_id)] = {"kind": "llm", "node": node, "t0": time.perf_counter()}
        log_event("llm_start", node=node, model=_model_name(serialized, metadata),
                  messages=_summ_messages(messages))

    def on_llm_end(self, response, *, run_id, parent_run_id=None, **kwargs) -> None:
        run = self._runs.pop(str(run_id), None)
        if not run:
            return
        text, tool_calls = _llm_text(response)
        log_event("llm_end", node=run["node"], elapsed_ms=_elapsed(run),
                  output=truncate(text, _PROMPT_LIMIT), tool_calls=tool_calls,
                  usage=_usage(response))

    def on_llm_error(self, error, *, run_id, parent_run_id=None, **kwargs) -> None:
        run = self._runs.pop(str(run_id), None)
        if not run:
            return
        log_event("llm_error", level="error", node=run["node"], elapsed_ms=_elapsed(run),
                  error=f"{type(error).__name__}: {error}")

    # ---------------- 工具 ----------------

    def on_tool_start(self, serialized, input_str, *, run_id, parent_run_id=None,
                      tags=None, metadata=None, inputs=None, **kwargs) -> None:
        name = (serialized or {}).get("name") or "tool"
        self._runs[str(run_id)] = {"kind": "tool", "node": (metadata or {}).get("langgraph_node"),
                                   "t0": time.perf_counter(), "name": name}
        log_event("tool_start", node=(metadata or {}).get("langgraph_node"), tool=name,
                  input=truncate(inputs if inputs is not None else input_str, _PROMPT_LIMIT))

    def on_tool_end(self, output, *, run_id, parent_run_id=None, **kwargs) -> None:
        run = self._runs.pop(str(run_id), None)
        if not run:
            return
        log_event("tool_end", node=run.get("node"), tool=run.get("name"),
                  elapsed_ms=_elapsed(run), output=truncate(output, _PROMPT_LIMIT))

    def on_tool_error(self, error, *, run_id, parent_run_id=None, **kwargs) -> None:
        run = self._runs.pop(str(run_id), None)
        if not run:
            return
        log_event("tool_error", level="error", node=run.get("node"), tool=run.get("name"),
                  elapsed_ms=_elapsed(run), error=f"{type(error).__name__}: {error}")


class StreamProgressHandler(BaseCallbackHandler):
    """把节点执行进度投递到 queue,供 SSE 接口边执行边返回。"""

    raise_error = False

    def __init__(self, events: queue.Queue) -> None:
        self.events = events

    def on_chain_start(self, serialized, inputs, *, run_id, parent_run_id=None,
                       tags=None, metadata=None, **kwargs) -> None:
        node = (metadata or {}).get("langgraph_node")
        if not node or not any(str(t).startswith("graph:step:") for t in (tags or [])):
            return
        label = _NODE_LABELS.get(node) or f"正在执行:{node}"
        self.events.put({
            "type": "progress",
            "phase": "node",
            "node": node,
            "label": label,
        })


# ---------------- 摘要:只记排查需要的,不把整份 state 灌进日志 ----------------


def _elapsed(run: dict) -> float:
    return round((time.perf_counter() - run["t0"]) * 1000, 1)


def _summ_input(state: dict) -> dict:
    out = {k: truncate(state[k], _PROMPT_LIMIT) for k in _INPUT_KEYS if state.get(k) is not None}
    plan = state.get("plan")
    if isinstance(plan, dict):
        out["plan"] = _plan_brief(plan)
    messages = state.get("messages")
    if isinstance(messages, list):
        out["history_len"] = len(messages)
    return out


def _summ_output(output: dict) -> dict:
    if not isinstance(output, dict):
        return {"value": truncate(output, _PROMPT_LIMIT)}
    out = {}
    for key in _OUTPUT_KEYS:
        if output.get(key) is not None:
            out[key] = truncate(output[key], _REPLY_LIMIT if key == "reply" else _PROMPT_LIMIT)
    plan = output.get("plan")
    if isinstance(plan, dict):
        out["plan"] = _plan_brief(plan)
    elif "plan" in output:
        out["plan"] = None
    return out


def _plan_brief(plan: dict) -> dict:
    return {
        "title": plan.get("title"),
        "destination": plan.get("destination"),
        "day_count": plan.get("day_count") or len(plan.get("days") or []),
    }


def _model_name(serialized, metadata) -> str | None:
    name = (metadata or {}).get("ls_model_name")
    if name:
        return str(name)
    kwargs = (serialized or {}).get("kwargs") or {}
    return kwargs.get("model_name") or kwargs.get("model") or (serialized or {}).get("name")


def _summ_messages(batches) -> list[dict]:
    out = []
    for batch in batches or []:
        for msg in batch or []:
            if not isinstance(msg, BaseMessage):
                out.append({"role": "unknown", "content": truncate(msg, _PROMPT_LIMIT)})
                continue
            out.append({
                "role": msg.type,
                "content": truncate(msg.content, _PROMPT_LIMIT),
            })
    if len(out) > _MAX_MESSAGES:
        omitted = len(out) - _MAX_MESSAGES
        out = out[-_MAX_MESSAGES:]
        out.insert(0, {"role": "system", "content": f"…(省略前 {omitted} 条消息)"})
    return out


def _llm_text(response) -> tuple[str, list[str]]:
    try:
        gen = response.generations[0][0]
    except (AttributeError, IndexError, TypeError):
        return "", []
    message = getattr(gen, "message", None)
    if message is not None:
        calls = [str(c.get("name")) for c in (getattr(message, "tool_calls", None) or [])
                 if isinstance(c, dict) and c.get("name")]
        return str(getattr(message, "content", "") or ""), calls
    return str(getattr(gen, "text", "") or ""), []


def _usage(response) -> dict | None:
    try:
        message = response.generations[0][0].message
        usage = getattr(message, "usage_metadata", None)
        if usage:
            return {k: usage.get(k) for k in ("input_tokens", "output_tokens", "total_tokens")}
    except Exception:
        pass
    llm_output = getattr(response, "llm_output", None) or {}
    usage = llm_output.get("token_usage") or llm_output.get("usage")
    return usage if isinstance(usage, dict) else None
