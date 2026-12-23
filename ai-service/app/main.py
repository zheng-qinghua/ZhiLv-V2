"""DeepSeek 接入 + 单轮生成 + 对话式(/chat)。

  GET  /health              健康检查
  POST /generate            收 TripRequest → 调 DeepSeek → 返回 TripPlan JSON
  POST /chat                收 {thread_id,message,action} → 对话式一轮(状态在 Redis,见 app/chat)
"""
from __future__ import annotations

import json
import queue
import threading
import time

from fastapi import FastAPI, HTTPException
from fastapi.responses import StreamingResponse

from app.callbacks import AgentLogHandler
from app.chat import handle_turn
from app.config import LLM_MODEL
from app.llm import generate_trip_plan
from app.logs import bind_request, log_event, setup_logging, truncate
from app.models import TripRequest
from app.models.chat import ChatTurnInput

setup_logging()

app = FastAPI(title="智旅云图 ai-service", version="0.3.0")


@app.get("/health")
def health():
    return {"status": "ok", "service": "ai-service", "model": LLM_MODEL}


@app.post("/generate")
def generate(req: TripRequest):
    bind_request()
    started = time.perf_counter()
    log_event("generate_start", destination=req.destination, start_date=req.start_date,
              end_date=req.end_date, travelers=req.travelers, budget=req.budget)
    try:
        plan = generate_trip_plan(req, callbacks=[AgentLogHandler()])
    except HTTPException:
        raise
    except Exception as exc:
        log_event("generate_error", level="error", elapsed_ms=_elapsed(started),
                  error=f"{type(exc).__name__}: {exc}")
        raise HTTPException(status_code=503, detail=f"AI 生成失败:{type(exc).__name__}:{exc}")
    log_event("generate_end", elapsed_ms=_elapsed(started), destination=plan.destination,
              day_count=plan.day_count, title=truncate(plan.title, 200))
    return plan.model_dump()


@app.post("/chat")
def chat(req: ChatTurnInput):
    try:
        return handle_turn(req.thread_id, req.message, req.action)
    except Exception as exc:
        log_event("chat_turn_error", level="error", thread_id=req.thread_id, action=req.action,
                  error=f"{type(exc).__name__}: {exc}")
        # 对话内部失败不裸抛:回 failed 让前端在气泡里展示,可重试
        return {
            "reply": f"处理失败:{type(exc).__name__}:{exc}",
            "status": "failed",
            "ready": False,
            "params": None,
        }


@app.post("/chat/stream")
def chat_stream(req: ChatTurnInput):
    """与 /chat 同逻辑,但以 SSE 流式返回节点执行进度,最后返回最终结果。"""

    def event_stream():
        events: queue.Queue = queue.Queue()
        events.put({
            "type": "progress",
            "phase": "start",
            "label": "已收到需求,正在准备处理",
        })

        result_holder = {}

        def worker():
            try:
                result_holder["value"] = handle_turn(
                    req.thread_id,
                    req.message,
                    req.action,
                    progress_queue=events,
                )
                events.put({"type": "final", "data": result_holder["value"]})
            except Exception as exc:
                events.put({
                    "type": "error",
                    "message": f"{type(exc).__name__}:{exc}",
                })

        thread = threading.Thread(target=worker, daemon=True)
        thread.start()

        while True:
            try:
                item = events.get(timeout=15)
            except queue.Empty:
                if not thread.is_alive():
                    break
                continue
            yield f"data: {json.dumps(item, ensure_ascii=False)}\n\n"
            if item.get("type") in ("final", "error"):
                break

    return StreamingResponse(
        event_stream(),
        media_type="text/event-stream",
        headers={
            "Cache-Control": "no-cache",
            "X-Accel-Buffering": "no",
        },
    )


def _elapsed(started: float) -> float:
    return round((time.perf_counter() - started) * 1000, 1)
