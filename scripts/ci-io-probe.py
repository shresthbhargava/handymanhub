"""TEMPORARY diagnostic for the flaky e2e job: is MySQL's commit latency tied to disk writeback?

Twice a second: one insert + commit on a side database, and the kernel's dirty and
writeback page counts and I/O pressure. Runs until killed, then prints a summary.
"""
import signal
import sys
import time

import pymysql

samples = []


def meminfo():
    values = {}
    with open("/proc/meminfo") as f:
        for line in f:
            key, rest = line.split(":", 1)
            if key in ("Dirty", "Writeback"):
                values[key] = int(rest.split()[0]) // 1024  # MB
    return values


def io_full_avg10():
    try:
        with open("/proc/pressure/io") as f:
            for line in f:
                if line.startswith("full"):
                    return float(line.split()[1].split("=")[1])
    except OSError:
        pass
    return -1.0


def report(*_):
    print(f"ci-io-probe: {len(samples)} samples")
    slow = [s for s in samples if s[1] >= 0.2]
    print(f"ci-io-probe: commits >= 200 ms: {len(slow)}, >= 1 s: {sum(1 for s in samples if s[1] >= 1)}")
    if samples:
        worst = max(samples, key=lambda s: s[1])
        print(f"ci-io-probe: worst commit {worst[1]*1000:.0f} ms at {worst[0]}")
    for when, latency, dirty, writeback, pressure in samples:
        if latency >= 0.2 or dirty >= 200 or writeback >= 50:
            print(f"ci-io-probe: {when} commit={latency*1000:.0f}ms dirty={dirty}MB writeback={writeback}MB io_full_avg10={pressure}")
    sys.stdout.flush()
    sys.exit(0)


signal.signal(signal.SIGTERM, report)
signal.signal(signal.SIGINT, report)

conn = pymysql.connect(host="127.0.0.1", port=3306, user="root", password="root", autocommit=False)
cur = conn.cursor()
cur.execute("create database if not exists ci_io_probe")
cur.execute("create table if not exists ci_io_probe.t (id int auto_increment primary key, at varchar(32))")
conn.commit()
while True:
    when = time.strftime("%H:%M:%S")
    start = time.monotonic()
    cur.execute("insert into ci_io_probe.t (at) values (%s)", (when,))
    conn.commit()
    latency = time.monotonic() - start
    m = meminfo()
    samples.append((when, latency, m.get("Dirty", -1), m.get("Writeback", -1), io_full_avg10()))
    time.sleep(0.5)
