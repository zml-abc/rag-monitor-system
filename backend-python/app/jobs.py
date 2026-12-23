# -*- coding: utf-8 -*-
"""后台任务：/api/jobs/* 的作业注册表与执行器。

单进程内运行，最多 2 个并发作业（与 rk-system 的单进程定位一致）。
作业结果保留 30 分钟，前端轮询 /api/jobs/{id} 取 status/percent/stage/result。
"""
import threading
import time
import uuid
from concurrent.futures import ThreadPoolExecutor

from app.progress import Progress

_LOCK = threading.Lock()
_JOBS: dict[str, "Job"] = {}
_EXECUTOR = ThreadPoolExecutor(max_workers=2, thread_name_prefix="rk-job")
_TTL_SECONDS = 30 * 60
_MAX_JOBS = 50


class Job:
    def __init__(self, kind: str) -> None:
        self.id = uuid.uuid4().hex[:12]
        self.kind = kind
        self.status = "running"
        self.progress = Progress()
        self.result = None
        self.error = None
        self.created = time.time()
        self.finished: float | None = None

    def snapshot(self) -> dict:
        return {
            "id": self.id,
            "kind": self.kind,
            "status": self.status,
            "percent": self.progress.percent,
            "stage": self.progress.stage,
            "error": self.error,
            "elapsed": round((self.finished or time.time()) - self.created, 1),
            "result": self.result if self.status == "done" else None,
        }


def _cleanup_locked() -> None:
    now = time.time()
    expired = [jid for jid, job in _JOBS.items()
               if job.finished and now - job.finished > _TTL_SECONDS]
    for jid in expired:
        _JOBS.pop(jid, None)
    if len(_JOBS) > _MAX_JOBS:
        finished = sorted((job for job in _JOBS.values() if job.finished),
                          key=lambda job: job.finished or 0)
        for job in finished[:len(_JOBS) - _MAX_JOBS]:
            _JOBS.pop(job.id, None)


def submit(kind: str, work) -> Job:
    """提交作业；`work(progress)` 在后台线程执行，返回值作为 result。"""
    job = Job(kind)
    with _LOCK:
        _cleanup_locked()
        _JOBS[job.id] = job

    def run() -> None:
        try:
            job.result = work(job.progress)
            job.progress.finish()
            job.status = "done"
        except Exception as exc:  # noqa: BLE001 - 需要把任意失败转成前端可读文案
            job.progress.stop()
            detail = getattr(exc, "detail", None)
            job.error = str(detail or exc) or type(exc).__name__
            job.status = "error"
        finally:
            job.finished = time.time()

    _EXECUTOR.submit(run)
    return job


def get(job_id: str) -> Job | None:
    with _LOCK:
        return _JOBS.get(job_id)