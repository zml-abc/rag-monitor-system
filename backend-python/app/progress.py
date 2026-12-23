# -*- coding: utf-8 -*-
"""长任务的进度上报。

同步接口（/api/parse 等）仍然一次返回；需要百分比的调用方改走
/api/jobs/*，由后台线程执行并在 `Progress` 上写 percent/stage，
前端轮询 /api/jobs/{id} 拿百分比。

百分比只升不降；`estimate()` 用于无法细分的长等待（例如一次视觉模型调用），
按预计耗时把进度从 start 平滑推到 end（封顶 99%，结束时由 finish() 置 100）。
"""
import threading
import time


class Progress:
    def __init__(self) -> None:
        self._lock = threading.Lock()
        self._percent = 0
        self._stage = "准备中"
        self._stop = threading.Event()

    @property
    def percent(self) -> int:
        with self._lock:
            return self._percent

    @property
    def stage(self) -> str:
        with self._lock:
            return self._stage

    def set(self, percent: int, stage: str | None = None) -> None:
        with self._lock:
            self._percent = max(self._percent, min(99, int(percent)))
            if stage:
                self._stage = stage

    def estimate(self, start: int, end: int, seconds: float, stage: str) -> None:
        """按预计耗时把进度从 start 推进到 end，用于一次性的长调用。"""
        self.stop()
        with self._lock:
            self._percent = max(self._percent, min(99, int(start)))
            self._stage = stage
        self._stop.clear()

        def run() -> None:
            began = time.time()
            while not self._stop.wait(0.4):
                ratio = min(1.0, (time.time() - began) / max(1.0, float(seconds)))
                with self._lock:
                    target = int(start + (end - start) * ratio)
                    if target > self._percent:
                        self._percent = min(99, target)
                        self._stage = stage

        threading.Thread(target=run, daemon=True).start()

    def stop(self) -> None:
        self._stop.set()

    def finish(self, stage: str = "完成") -> None:
        self.stop()
        with self._lock:
            self._percent = 100
            self._stage = stage