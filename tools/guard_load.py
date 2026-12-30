"""Bound simultaneous timed searches without changing QuickSession grants."""
import ctypes
import os
import threading
import time
from contextlib import contextmanager


def sample():
    """Windows cumulative busy/total ticks and available physical bytes."""
    kernel = ctypes.windll.kernel32
    idle, system, user = (ctypes.c_ulonglong() for _ in range(3))
    if not kernel.GetSystemTimes(ctypes.byref(idle), ctypes.byref(system), ctypes.byref(user)):
        raise ctypes.WinError()
    # MEMORYSTATUSEX starts with two DWORDs, then seven DWORDLONGs.
    memory = (ctypes.c_ulonglong * 8)(64)
    if not kernel.GlobalMemoryStatusEx(ctypes.byref(memory)):
        raise ctypes.WinError()
    total = system.value + user.value
    return total - idle.value, total, memory[2]


def capacity(cores, busy, running, limit):
    # Leave at least two thirds of the requested slots running even when
    # another application keeps the host busy for the entire suite.
    floor = (2 * limit + 2) // 3
    if busy > .80:
        return max(floor, running - max(1, round((busy - .70) * cores)))
    if busy < .65:
        return min(limit, max(floor, running + max(1, round((.70 - busy) * cores))))
    return max(floor, running)


class LoadGate:
    def __init__(self, limit):
        self.limit = self.slots = limit
        self.lock = threading.Lock()
        self.active = []
        self.cores = os.cpu_count() or 1
        self.last = sample()
        self.load = None
        self.updated = time.monotonic()

    def schedule(self):
        # Keep long and local jobs first. Each surviving process advances
        # one position when an earlier worker exits, even under steady load.
        self.active.sort(key=lambda marker: marker.parent.name)
        for i, marker in enumerate(self.active):
            if i >= self.slots:
                marker.touch()
            else:
                marker.unlink(missing_ok=True)

    def update(self):
        now = time.monotonic()
        if now - self.updated < 2:
            return
        busy, total, free = sample()
        elapsed = total - self.last[1]
        if elapsed <= 0:
            return
        self.load = (busy - self.last[0]) / elapsed
        self.updated, self.last = now, (busy, total, free)
        slots = capacity(self.cores, self.load, min(len(self.active), self.slots), self.limit)
        if slots != self.slots:
            self.slots = slots
            self.schedule()
            print(f"Timed search slots={slots}/{self.limit} host CPU={self.load:.0%}", flush=True)

    @contextmanager
    def admit(self, root, *, quiet=False):
        marker = root / "pause"
        start = time.monotonic()
        while True:
            with self.lock:
                self.update()
                # Reserve space for each 2 GiB heap, including near-simultaneous
                # launches before the OS has seen the processes allocate.
                # Defer a load-sensitive launch before its clock starts.
                # Never interrupt a running solve or add time to its budget.
                ready = not quiet or (self.load is not None and self.load < .65)
                if ready and self.last[2] >= 2304 * 1024**2:
                    self.active.append(marker)
                    self.schedule()
                    self.last = (*self.last[:2], self.last[2] - 2048 * 1024**2)
                    break
            if time.monotonic() - start > 900:
                raise TimeoutError(f"Host remained busy before starting {root}")
            time.sleep(.5)
        try:
            yield
        finally:
            with self.lock:
                self.active.remove(marker)
                self.schedule()

    def run(self, child, timeout):
        end = time.monotonic() + timeout
        while child.poll() is None:
            with self.lock:
                self.update()
            if time.monotonic() >= end:
                raise TimeoutError(f"Timed out waiting for JVM {child.pid}")
            time.sleep(.5)
        return child.returncode
