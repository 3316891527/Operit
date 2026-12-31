"""把发行构建的瞬时资源用量直接写入作业日志，主机失联时不依赖收尾上传。"""

from pathlib import Path
import shutil
import signal


def read_metric(path: Path) -> str:
    # PSI、cgroup 控制器和短生命周期进程的文件不一定可读，不把缺失当作零。
    try:
        return path.read_text(encoding="utf-8", errors="replace").strip()
    except OSError:
        return ""


def cgroup_dir(proc: Path, root: Path) -> Path | None:
    for line in read_metric(proc / "self/cgroup").splitlines():
        if line.startswith("0::/"):
            relative = Path(line.removeprefix("0::/"))
            if ".." not in relative.parts and not relative.is_absolute():
                return root / relative
    return None


def sample(proc: Path, group: Path | None) -> str:
    fields = []
    for line in read_metric(proc / "meminfo").splitlines():
        key, _, value = line.partition(":")
        if key in {"MemTotal", "MemAvailable", "SwapTotal", "SwapFree"}:
            fields.append(f"{key}MiB={int(value.split()[0]) // 1024}")
    # 系统计数可覆盖当前进程组以外的 OOM，只有增量能说明采样期间发生过事件。
    for line in read_metric(proc / "vmstat").splitlines():
        if line.startswith("oom_kill "):
            fields.append(f"system_oom_kill={int(line.split()[1])}")
    for line in read_metric(proc / "pressure/memory").splitlines():
        kind, *metrics = line.split()
        for metric in metrics:
            if kind in {"some", "full"} and metric.startswith("avg10="):
                fields.append(f"psi_{kind}_{metric}")
    if group is not None:
        for key in ("current", "peak", "max", "swap.current", "swap.peak"):
            value = read_metric(group / f"memory.{key}")
            if value.isdigit():
                fields.append(f"cgroup_{key}MiB={int(value) // 1048576}")
            elif value == "max":
                fields.append(f"cgroup_{key}=max")
        for line in read_metric(group / "memory.events").splitlines():
            name, value = line.split()
            if name in {"oom", "oom_kill", "high", "max"}:
                fields.append(f"events_{name}={int(value)}")

    # 只读进程名和常驻内存，不记录命令行、系统属性或环境变量。
    java = []
    for process in proc.glob("[0-9]*"):
        if read_metric(process / "comm") != "java":
            continue
        for line in read_metric(process / "status").splitlines():
            if line.startswith("VmRSS:"):
                java.append((int(line.split()[1]), process.name))
    largest = ",".join(f"{pid}:{rss // 1024}" for rss, pid in sorted(java, reverse=True)[:4])
    fields.append(f"javaCount={len(java)} javaRssMiB={sum(v for v, _ in java) // 1024}")
    fields.append(f"javaTopMiB=[{largest}] diskFreeMiB={shutil.disk_usage('.').free // 1048576}")
    return " ".join(fields)


if __name__ == "__main__":
    proc = Path("/proc")
    group = cgroup_dir(proc, Path("/sys/fs/cgroup"))
    # 由执行脚本结束采样时再读一次累计计数，记录最后一次定时采样之后的变化。
    # Linux 上同步等待信号，避免在异步信号处理函数里使用锁或输出日志。
    stopping = {signal.SIGTERM}
    signal.pthread_sigmask(signal.SIG_BLOCK, stopping)
    while True:
        print("[release-resources]", sample(proc, group), flush=True)
        if signal.sigtimedwait(stopping, 10) is not None:
            break
    print("[release-resources] final", sample(proc, group), flush=True)
