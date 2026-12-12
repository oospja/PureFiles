"""Read-only Redmi startup measurements. Restarts PureFiles, never clears data."""
import os
import re
import subprocess
import time
from pathlib import Path
from statistics import median

adb = Path(os.environ["LOCALAPPDATA"]) / "Android/Sdk/platform-tools/adb.exe"
package = "com.purefiles.explorer"


def shell(command):
    return subprocess.check_output([adb, "-d", "shell", command], text=True)


profile = shell("dumpsys batterystats --power-profile")
hz = int(shell("getconf CLK_TCK"))
currents = {}
for cluster in (0, 1):
    def values(key):
        pattern = rf"cpu\.{key}\.cluster{cluster}=\[([^\]]+)\]"
        return [float(x) for x in re.search(pattern, profile)[1].split(",")]
    currents[cluster] = dict(zip(values("core_speeds"), values("core_power"), strict=True))


def sample():
    result = shell(f"am start -S -W -n {package}/.app.MainActivity")
    assert "Status: ok" in result and "COLD" in result
    ms = int(re.search(r"TotalTime: (\d+)", result)[1])
    time.sleep(2)
    raw = shell(f'p=$(pidof {package}) && cat /proc/$p/task/*/time_in_state 2>/dev/null; '
                'echo STAT; cat /proc/$p/stat')
    states, stat = raw.split("STAT")
    ticks = sum(map(int, stat.split()[13:15]))
    ma_ticks = 0
    measured = 0
    for line in states.splitlines():
        if line.startswith("cpu"):
            cluster = {"cpu0": 0, "cpu6": 1}[line]
        else:
            freq, count = map(int, line.split())
            ma_ticks += currents[cluster][freq] * count
            measured += count
    mem = shell(f"dumpsys meminfo {package}")
    pss = int(re.search(r"TOTAL PSS:\s+(\d+)", mem)[1])
    # Charge estimate for threads still alive, excluding GPU, display and shared rails.
    return ms, round(pss / 1024, 2), ticks * 1000 / hz, measured * 1000 / hz, round(ma_ticks / hz / 3.6, 2)


if __name__ == "__main__":
    print("launch_ms PSS_MiB CPU_ms sampled_ms estimated_core_uAh")
    rows = []
    for _ in range(6):
        rows.append(sample())
        print(*rows[-1], flush=True)
    for group in (rows[:3], rows[3:]):
        print("median", *map(median, zip(*group)))
