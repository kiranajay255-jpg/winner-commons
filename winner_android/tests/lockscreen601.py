"""Read-only Android lab sampler. No raw dumps, serials, account data or production writes."""
import argparse
import json
import re
import subprocess
import time
from pathlib import Path

APP = 'cn.winnerclub.assistant.pilot'
WINDOW = 135 * 60
STEP = 180


def parse(raw):
    raw = raw.replace('\r', '')

    def field(pattern, text=raw):
        match = re.search(pattern, text, re.M)
        return match.group(1) if match else None

    job = field(r'^ *JOB #[^/\n]+/45017:[^\n]*cn\.winnerclub\.assistant\.pilot/\.CloudJob[^\n]*\n((?: +Last [^\n]+\n?)*)')
    powered = [field(r'^ *'+name+r' powered: (true|false)') for name in ('USB','AC','Wireless','Dock')]
    return dict(screen=field(r'mWakefulness=(\w+)'),wake=field(r'mLastWakeTime=(\d+)'),
                sleep=field(r'mLastSleepTime=(\d+)'),registered=job is not None,
                success=field(r'Last successful run: ([\d: -]+)',job or ''),
                failed=field(r'Last failed run: ([\d: -]+)',job or ''),
                charging=True if 'true' in powered else False if powered[:3]==['false']*3 else None,
                level=field(r'^ *level: (\d+)'))


def summarize(rows):
    first=rows[0]
    intact=(rows[-1]['elapsed']-first['elapsed']>=WINDOW and
            all(0<b['elapsed']-a['elapsed']<=STEP+60 for a,b in zip(rows,rows[1:])) and
            all(r.get('screen') in ('Dozing','Asleep') and r.get('wake') and r.get('sleep')
                and r['wake']==first.get('wake') and r['sleep']==first.get('sleep') for r in rows))
    changes=sum(bool(a.get('success') and b.get('success') and b['success']!=a['success'])
                for a,b in zip(rows,rows[1:]))
    return dict(screen_history_consistent=intact,registered_all=all(r.get('registered',False) for r in rows),
                scheduler_success_changes=changes,external_power_or_unknown=any(r.get('charging') is not False for r in rows),
                data_delivery='requires independent verification')


def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('--adb',required=True)
    p.add_argument('--out',type=Path,required=True)
    p.add_argument('--port',type=int,default=5037)
    args=p.parse_args()

    def adb(*cmd):
        return subprocess.check_output([args.adb,'-P',str(args.port),*cmd],stderr=subprocess.DEVNULL,
                                       timeout=25).decode('utf8','replace').strip()
    devices=[]
    for line in adb('devices').splitlines()[1:]:
        fields=line.split()
        if len(fields)!=2 or fields[1]!='device' or fields[0].startswith('emulator-'):
            continue
        serial=fields[0]
        if adb('-s',serial,'shell','getprop','ro.kernel.qemu')=='1':
            continue
        if not re.search(r'\bversionName=0\.60\.1\s*$',adb('-s',serial,'shell','dumpsys','package',APP),re.M):
            continue
        devices.append(serial)
    if len(devices)!=2:
        raise SystemExit('Expected exactly two authorized physical devices with 0.60.1')
    histories=[[],[]]
    command=('dumpsys power | grep -E "mWakefulness=|mLastWakeTime=|mLastSleepTime="; '
             'dumpsys jobscheduler '+APP+' | grep -E "JOB #|Last successful run:|Last failed run:"; '
             'dumpsys battery | grep -E "powered:|level:"')
    with args.out.open('x',encoding='utf8') as f:
        start=time.monotonic()
        while True:
            for index,serial in enumerate(devices):
                try:
                    sample=parse(adb('-s',serial,'shell',command)+'\n')
                except (OSError,subprocess.SubprocessError):
                    sample={'error':'sample unavailable'}
                sample.update(device=index+1,elapsed=round(time.monotonic()-start,2))
                histories[index].append(sample)
                print(json.dumps(sample),file=f,flush=True)
            if all(h[-1]['elapsed']-h[0]['elapsed']>=WINDOW for h in histories):
                break
            time.sleep(STEP)
    print(json.dumps([summarize(h) for h in histories]))


if __name__=='__main__':
    main()
