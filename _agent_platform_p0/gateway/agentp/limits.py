"""Provider 并发许可与熔断。

为什么这不是可选优化
--------------------
本项目实锤：MiniMax 中转 `poolSize=1`，并发即 504。所以网关必须有
**Provider 维度**的信号量 + 有界队列。把它做成全局并发池是错的：
不同 Provider 的容量差两个数量级（omniroute=1，本地 vllm=4+）。

顺序约束（规范 02 第 5 节）
--------------------------
先过配额闸门、再抢并发许可。反过来的话会出现"抢到许可但没钱"的无效占用，
在 1 并发的 Provider 上等于把唯一的坑占住再吐出来，尾部延迟会被放大。

拿不到许可**不扣费**——与既有"MiniMax 调用失败不扣费"的口径一致。
"""

from __future__ import annotations

import threading
import time
from collections import deque

from .errors import ApiError


class Breaker:
    """滑动窗口错误率熔断 + 半开单探针。

    half_open 只放 1 个探针是必须的：否则恢复瞬间全量打回去，
    对 poolSize=1 的通道等于二次 DDoS。
    """

    def __init__(self, error_rate: float = 0.3, window_s: int = 60, open_s: int = 30):
        self.error_rate = error_rate
        self.window_s = window_s
        self.open_s = open_s
        self._events: deque[tuple[float, bool]] = deque()
        self._opened_at: float | None = None
        self._probe_inflight = False
        self._lock = threading.Lock()

    def _prune(self, now: float) -> None:
        cutoff = now - self.window_s
        while self._events and self._events[0][0] < cutoff:
            self._events.popleft()

    def state(self) -> str:
        with self._lock:
            if self._opened_at is None:
                return "closed"
            if time.monotonic() - self._opened_at < self.open_s:
                return "open"
            return "half_open"

    def allow(self) -> tuple[bool, str]:
        """返回 (是否放行, 原因)。半开状态下只有拿到探针名额的请求能过。"""
        with self._lock:
            now = time.monotonic()
            if self._opened_at is None:
                return True, "closed"
            if now - self._opened_at < self.open_s:
                return False, "open"
            if self._probe_inflight:
                return False, "half_open_busy"
            self._probe_inflight = True
            return True, "half_open"

    def record(self, ok: bool) -> None:
        with self._lock:
            now = time.monotonic()
            if self._opened_at is not None and now - self._opened_at >= self.open_s:
                # 半开探针结果决定去留
                self._probe_inflight = False
                if ok:
                    self._opened_at = None
                    self._events.clear()
                else:
                    self._opened_at = now
                return
            self._events.append((now, ok))
            self._prune(now)
            if len(self._events) < 10:
                # 样本太少不熔断，避免冷启动时偶发一个错误就开闸
                return
            errs = sum(1 for _, o in self._events if not o)
            if errs / len(self._events) > self.error_rate:
                self._opened_at = now
                self._probe_inflight = False


class ProviderGate:
    """信号量 + 有界队列。队列满立即拒，排队超时也拒，两者都是 PROVIDER_BUSY。"""

    def __init__(self, name: str, concurrency: int, queue_max: int,
                 queue_timeout_ms: int, breaker: dict | None = None):
        self.name = name
        self.concurrency = max(1, int(concurrency))
        self.queue_max = max(0, int(queue_max))
        self.queue_timeout_ms = int(queue_timeout_ms)
        self._perm = threading.Semaphore(self.concurrency)
        # 总名额 = 在途 + 排队。这样排队数天然有界，不需要单独维护队列容器。
        self._slots = threading.BoundedSemaphore(self.concurrency + self.queue_max)
        b = breaker or {}
        self.breaker = Breaker(
            error_rate=float(b.get("error_rate", 0.3)) if b else 0.3,
            window_s=int(b.get("window_s", 60)) if b else 60,
            open_s=int(b.get("open_s", 30)) if b else 30,
        )
        self._stats_lock = threading.Lock()
        self._in_flight = 0
        self._queued = 0
        self._rejected = 0

    def check_breaker(self) -> None:
        ok, why = self.breaker.allow()
        if not ok:
            raise ApiError("PROVIDER_ERROR",
                           f"provider {self.name} 熔断中（{why}）",
                           {"provider": self.name, "breaker": why})

    def acquire(self) -> None:
        if not self._slots.acquire(blocking=False):
            with self._stats_lock:
                self._rejected += 1
            raise ApiError("PROVIDER_BUSY",
                           f"provider {self.name} 队列已满（{self.concurrency}+{self.queue_max}）",
                           {"provider": self.name, "reason": "queue_full"})
        with self._stats_lock:
            self._queued += 1
        got = self._perm.acquire(timeout=self.queue_timeout_ms / 1000.0)
        with self._stats_lock:
            self._queued -= 1
        if not got:
            self._slots.release()
            with self._stats_lock:
                self._rejected += 1
            raise ApiError("PROVIDER_BUSY",
                           f"provider {self.name} 排队超过 {self.queue_timeout_ms}ms",
                           {"provider": self.name, "reason": "queue_timeout"})
        with self._stats_lock:
            self._in_flight += 1

    def release(self) -> None:
        with self._stats_lock:
            self._in_flight = max(0, self._in_flight - 1)
        self._perm.release()
        self._slots.release()

    def snapshot(self) -> dict:
        with self._stats_lock:
            return {
                "provider": self.name,
                "concurrency": self.concurrency,
                "queue_max": self.queue_max,
                "in_flight": self._in_flight,
                "queued": self._queued,
                "rejected": self._rejected,
                "breaker": self.breaker.state(),
            }


class GateRegistry:
    def __init__(self, config):
        self._gates = {
            p.name: ProviderGate(
                p.name, p.concurrency, p.queue_max, p.queue_timeout_ms, p.breaker
            )
            for p in config.providers.values()
        }

    def get(self, name: str) -> ProviderGate:
        g = self._gates.get(name)
        if g is None:
            raise ApiError("PROVIDER_NOT_CONFIGURED", f"未配置 provider={name}")
        return g

    def snapshot(self) -> list[dict]:
        return [g.snapshot() for g in self._gates.values()]
