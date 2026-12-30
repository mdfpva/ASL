"""Run on Android ARM64 with extracted distro directories containing htop."""
import fcntl
import os
from pathlib import Path
import pty
import select
import subprocess
import sys
import tempfile
import termios
import time

native = Path(__file__).resolve().parents[1] / "app/build/generated/native/jniLibs/arm64-v8a"


def acquire_terminal():
    os.setsid()
    fcntl.ioctl(0, termios.TIOCSCTTY, 0)


def check(root, tmp):
    env = dict(PROOT_TMP_DIR=tmp, PROOT_LOADER=str(native / "libproot_loader.so"),
               LD_LIBRARY_PATH=str(native), TERM="xterm-256color", HOME="/root",
               PATH="/usr/bin:/bin", LC_ALL="C")
    cmd = [native / "libproot.so", "-0", "-r", root, "-w", "/root",
           "-b", "/dev", "-b", "/proc", "-b", "/sys"]
    probe = """
        set -e
        cd /proc
        exec 3< stat
        for file in uptime loadavg self/stat meminfo; do
            read -r line < "$file"
            echo "$line"
        done
        sleep 1
        read -r line < uptime
        echo "$line"
        for fd in current original; do
            echo "$fd"
            if [ "$fd" = current ]; then exec 4< stat; else exec 4<&3; fi
            while read -r key value; do
                case "$key" in
                    cpu*) echo "$key $value" ;;
                    btime) echo "$value"; break ;;
                esac
            done <&4
        done
    """
    data = subprocess.check_output(cmd + ["/bin/sh", "-c", probe], env=env,
                                   timeout=15, text=True).splitlines()
    split = data.index("original")
    current, original = data[6:split-1], data[split+1:-1]
    assert len(current) == len(original) >= 2 and current[0].startswith("cpu "), data
    for old, new in zip(original, current):
        assert old.split()[0] == new.split()[0]
        before, after = [list(map(int, row.split()[1:])) for row in (old, new)]
        assert sum(after) > sum(before) and all(a >= b for a, b in zip(after, before)), data
    uptime = float(data[4].split()[0])
    assert uptime > float(data[0].split()[0]), data
    assert abs(time.time() - uptime - int(data[split-1])) < 5, data
    assert abs(int(data[-1]) - int(data[split-1])) <= 1, data
    assert len(data[1].split()) >= 3 and all(float(x) >= 0 for x in data[1].split()[:3])
    assert "(" in data[2] and data[3].startswith("MemTotal:"), data

    master, slave = pty.openpty()
    termios.tcsetwinsize(slave, (24, 46))
    output = bytearray()
    try:
        with subprocess.Popen(cmd + ["/usr/bin/htop", "-d", "5"], env=env,
                              stdin=slave, stdout=slave, stderr=slave,
                              preexec_fn=acquire_terminal) as proc:
            try:
                deadline = time.monotonic() + 10
                while b"Help" not in output and proc.poll() is None and time.monotonic() < deadline:
                    if select.select([master], [], [], 0.1)[0]:
                        output.extend(os.read(master, 16384))
                assert b"Help" in output and b"Quit" not in output, output[-500:]
                termios.tcsetwinsize(master, (32, 120))
                output.clear()
                deadline = time.monotonic() + 4
                refreshed = False
                while time.monotonic() < deadline and proc.poll() is None:
                    if select.select([master], [], [], 0.1)[0]:
                        output.extend(os.read(master, 16384))
                        if time.monotonic() > deadline - 2:
                            refreshed = True
                assert proc.poll() is None and b"Quit" in output and b"htop" in output, output[-500:]
                assert refreshed, "No terminal updates after startup"
                os.write(master, b"q")
                assert proc.wait(timeout=5) == 0
            finally:
                if proc.poll() is None:
                    proc.kill()
    finally:
        os.close(slave)
        os.close(master)
    print(root, "PASS", len(output), "terminal bytes")


if len(sys.argv) < 2:
    sys.exit("Usage: python scripts/test-htop.py ROOTFS [ROOTFS ...]")
for directory in sys.argv[1:]:
    with tempfile.TemporaryDirectory() as tmp:
        check(Path(directory).resolve(), tmp)
