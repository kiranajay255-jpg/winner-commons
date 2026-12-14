"""Opt-in foreground supervisor. Clean stop exits; only crashed children restart."""
import argparse
from datetime import datetime, timezone
import json
from pathlib import Path
import subprocess
import sys
import time
import local_launcher as launcher


def command(root):
    args=['start','--home',str(root)]
    return [sys.executable,*args] if getattr(sys,'frozen',False) else [sys.executable,str(Path(__file__).with_name('host_cli.py')),*args]


def run(root, limit=3, delay=2, popen=subprocess.Popen, sleep=time.sleep):
    if not 0<=limit<=5 or not 1<=delay<=30:raise ValueError('重启次数须0—5，间隔须1—30秒')
    root=launcher.home_path(str(root));launcher.preflight(root)
    # A separate OS lock protects the watchdog, not the business database lock.
    from contextlib import contextmanager
    from local_launcher import instance_lock
    guard=root/'logs/supervisor';guard.mkdir(exist_ok=True)
    with instance_lock(guard):
        if launcher.status(root).get('running'):raise ValueError('主机已在运行；未接管或重复启动')
        attempts=0
        while True:
            launcher.atomic_json(root/'logs/supervisor-status.json',dict(state='starting',attempt=attempts,at=datetime.now(timezone.utc).isoformat()))
            with (root/'logs/supervised.stdout.log').open('ab') as out,(root/'logs/supervised.stderr.log').open('ab') as err:
                child=popen(command(root),stdout=out,stderr=err,creationflags=getattr(subprocess,'CREATE_NO_WINDOW',0))
                try:code=child.wait()
                except KeyboardInterrupt:
                    launcher.stop(root);child.wait(timeout=20);code=0
            if code==0:
                launcher.atomic_json(root/'logs/supervisor-status.json',dict(state='stopped',reason='normal-stop',attempt=attempts));return 0
            if attempts>=limit:
                launcher.atomic_json(root/'logs/supervisor-status.json',dict(state='needs-attention',reason='restart-limit',attempt=attempts,exit_code=code));return 2
            # Do not create a second instance if another host took the lock.
            if launcher.status(root).get('running'):raise ValueError('检测到其他主机实例，停止自动重启')
            sleep(min(30,delay*2**attempts));attempts+=1


def main(argv=None):
    p=argparse.ArgumentParser();p.add_argument('--home',required=True);p.add_argument('--restart-limit',type=int,default=3);p.add_argument('--delay',type=int,default=2);a=p.parse_args(argv)
    try:return run(Path(a.home),a.restart_limit,a.delay)
    except (ValueError,OSError,RuntimeError) as exc:print(str(exc),file=sys.stderr);return 2
