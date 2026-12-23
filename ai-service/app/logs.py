"""结构化日志:JSON Lines 落盘 + stdout。

每条日志是一个 JSON 对象,固定带 ts/level/event,并自动附加当前请求的
trace_id(会话 id 或请求 id)和 turn_id。多 Agent 节点与 LLM 输出由
app/callbacks.py 用同一套格式写入,排查时按 trace_id 一 grep 就是整轮链路。

环境变量:LOG_DIR、LOG_LEVEL、LOG_RETENTION_DAYS、LOG_FIELD_MAX_CHARS。
"""
from __future__ import annotations

import json
import logging
import os
import sys
import uuid
from contextvars import ContextVar
from datetime import datetime
from logging.handlers import TimedRotatingFileHandler
from pathlib import Path

from app.config import BASE_DIR

LOG_DIR = Path(os.getenv("LOG_DIR", str(BASE_DIR / "logs")))
LOG_LEVEL = os.getenv("LOG_LEVEL", "INFO").upper()
LOG_RETENTION_DAYS = int(os.getenv("LOG_RETENTION_DAYS", "7"))
FIELD_MAX_CHARS = int(os.getenv("LOG_FIELD_MAX_CHARS", "4000"))

logger = logging.getLogger("zhilv")
_configured = False

_trace_id: ContextVar[str | None] = ContextVar("zhilv_trace_id", default=None)
_thread_id: ContextVar[str | None] = ContextVar("zhilv_thread_id", default=None)
_turn_id: ContextVar[str | None] = ContextVar("zhilv_turn_id", default=None)

_LEVELS = {
    "debug": logging.DEBUG,
    "info": logging.INFO,
    "warning": logging.WARNING,
    "error": logging.ERROR,
}


class JsonFormatter(logging.Formatter):
    """一条日志一行 JSON;上下文字段由 contextvars 自动带上,不用每处手动传。"""

    def format(self, record: logging.LogRecord) -> str:
        payload = {
            "ts": datetime.now().astimezone().isoformat(timespec="milliseconds"),
            "level": record.levelname,
            "event": record.getMessage(),
        }
        for key, var in (("trace_id", _trace_id), ("thread_id", _thread_id), ("turn_id", _turn_id)):
            value = var.get()
            if value:
                payload[key] = value
        ctx = getattr(record, "ctx", None)
        if isinstance(ctx, dict):
            payload.update(ctx)
        if record.exc_info:
            payload["exc"] = self.formatException(record.exc_info)
        try:
            return json.dumps(payload, ensure_ascii=False, default=str)
        except Exception:
            return json.dumps({"ts": payload["ts"], "level": payload["level"],
                               "event": payload["event"], "log_error": "序列化失败"})


def setup_logging() -> None:
    """进程启动时调一次。重复调用无副作用(uvicorn reload 下模块会被重新导入)。"""
    global _configured
    if _configured:
        return
    try:
        # Windows 控制台默认 cp936,中文日志会直接抛 UnicodeEncodeError
        sys.stdout.reconfigure(encoding="utf-8", errors="backslashreplace")
    except Exception:
        pass

    LOG_DIR.mkdir(parents=True, exist_ok=True)
    formatter = JsonFormatter()

    file_handler = TimedRotatingFileHandler(
        LOG_DIR / "ai-service.jsonl",
        when="midnight",
        backupCount=LOG_RETENTION_DAYS,
        encoding="utf-8",
        delay=True,
    )
    file_handler.setFormatter(formatter)

    stream_handler = logging.StreamHandler(sys.stdout)
    stream_handler.setFormatter(formatter)

    logger.setLevel(_LEVELS.get(LOG_LEVEL.lower(), logging.INFO))
    logger.addHandler(file_handler)
    logger.addHandler(stream_handler)
    logger.propagate = False
    _configured = True


def bind_request(thread_id: str | None = None, request_id: str | None = None) -> dict:
    """每个请求入口调一次:绑定 trace_id/thread_id/turn_id,后续日志自动带上。"""
    trace = request_id or (str(thread_id) if thread_id else uuid.uuid4().hex)
    turn = uuid.uuid4().hex[:8]
    _trace_id.set(trace)
    _thread_id.set(str(thread_id) if thread_id else None)
    _turn_id.set(turn)
    return {"trace_id": trace, "thread_id": thread_id, "turn_id": turn}


def current_trace_id() -> str | None:
    return _trace_id.get()


def log_event(event: str, level: str = "info", **fields) -> None:
    """写一条事件日志。fields 里的 None 会被丢掉,避免日志里全是空字段。"""
    clean = {k: v for k, v in fields.items() if v is not None}
    logger.log(_LEVELS.get(level.lower(), logging.INFO), event, extra={"ctx": clean})


def truncate(value, limit: int = FIELD_MAX_CHARS):
    """把任意对象截断成可安全落盘的形状:字符串限长、容器限条数,防止日志爆盘。"""
    if value is None or isinstance(value, (bool, int, float)):
        return value
    if isinstance(value, str):
        if len(value) <= limit:
            return value
        return value[:limit] + f"…(截断,原长 {len(value)})"
    if isinstance(value, dict):
        return {str(k): truncate(v, limit) for k, v in list(value.items())[:60]}
    if isinstance(value, (list, tuple, set)):
        items = [truncate(v, limit) for v in list(value)[:60]]
        if len(value) > 60:
            items.append(f"…(共 {len(value)} 条)")
        return items
    return truncate(str(value), limit)
