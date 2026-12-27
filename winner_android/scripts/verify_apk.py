"""Inspect the actual signed APK, permissions and binary network policy."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import zipfile

ROOT=Path(__file__).resolve().parents[1]


def verify(apk,sdk):
    apk=Path(apk).resolve();sdk=Path(sdk).resolve()
    tools=next((sdk/'build-tools').rglob('aapt2.exe')).parent
    def run(*arguments):
        command=[str(arguments[0]),*[os.path.relpath(x,ROOT) if isinstance(x,Path) else str(x) for x in arguments[1:]]]
        result=subprocess.run(command,cwd=ROOT,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,check=True)
        return result.stdout.decode('utf-8',errors='replace')
    badging=run(tools/'aapt2.exe','dump','badging',apk)
    manifest=run(tools/'aapt2.exe','dump','xmltree',apk,'--file','AndroidManifest.xml')
    network=run(tools/'aapt2.exe','dump','xmltree',apk,'--file','res/xml/network_security_config.xml')
    assert "name='cn.winnerclub.assistant.pilot'" in badging
    assert "minSdkVersion:'26'" in badging and "targetSdkVersion:'35'" in badging
    assert re.findall(r"uses-permission: name='([^']+)'",badging)==['android.permission.RECEIVE_BOOT_COMPLETED','android.permission.INTERNET','android.permission.CAMERA','android.permission.ACCESS_NETWORK_STATE','android.permission.FOREGROUND_SERVICE','android.permission.FOREGROUND_SERVICE_DATA_SYNC','android.permission.POST_NOTIFICATIONS','android.permission.USE_BIOMETRIC']
    for field in ('debuggable','allowBackup','usesCleartextTraffic'):
        assert re.search(':'+field+r'\([^\n]+\)=false',manifest),field
    assert 'cleartextTrafficPermitted=false' in network
    assert '"system"' in network and '"user"' in network
    components=re.split(r'\n\s+E: (?:activity|service|receiver|provider) \(line=\d+\)',manifest)[1:]
    assert len(components)==23
    for name in ('.Live47','.CloudJob','.CloudDesk','.CampusActivity','.FocusReminder','.PhotoGrant','.WorkspaceJob','.MissionJob','.DeskWidget'):
        assert sum(('"' + name + '"') in c for c in components)==1
    assert any('".MissionJob"' in c and 'android.permission.BIND_JOB_SERVICE' in c for c in components)
    assert any('".CloudJob"' in c and 'android.permission.BIND_JOB_SERVICE' in c for c in components)
    assert any('".WorkspaceJob"' in c and 'android.permission.BIND_JOB_SERVICE' in c for c in components)
    assert any('".ReminderJob"' in c and 'android.permission.BIND_JOB_SERVICE' in c for c in components)
    assert manifest.count(':foregroundServiceType(')==3
    assert any('".Live47"' in c and ':foregroundServiceType(' in c for c in components)
    for component in components:
        launcher='".LocalHubActivity"' in component
        assert re.search(r':exported\([^\n]+\)='+('true' if launcher else 'false'),component)
    grants=[c for c in components if re.search(r':grantUriPermissions\([^\n]+\)=true',c)]
    assert len(grants)==2 and all(any('"'+name+'"' in c for c in grants) for name in ('.PhotoGrant','.LocalFileProvider'))
    assert any('".DeskWidget"' in c and 'android.appwidget.action.APPWIDGET_UPDATE' in c for c in components)
    extraction=run(tools/'aapt2.exe','dump','xmltree',apk,'--file','res/xml/data_extraction_rules.xml')
    assert 'E: cloud-backup ' in extraction and 'E: device-transfer ' in extraction
    for domain in ('root','file','database','sharedpref','external'):
        assert extraction.count('A: domain="'+domain+'"')==2
    with zipfile.ZipFile(apk) as archive:
        names=archive.namelist()
        assert 'classes.dex' in names and 'AndroidManifest.xml' in names
        assert 'assets/club.zip' in names
        for abi in ('arm64-v8a','armeabi-v7a','x86_64','x86'):
            assert 'lib/'+abi+'/libpython3.11.so' in names
        assert not any(name.endswith(('.db','.jks','.pk8','.keystore')) for name in names)
        assert all('assets/offline/'+name in names for name in ('index.html','workbench.js','workbench.css'))
        assert all('assets/library/'+name in names for name in ('welcome.md','resource-checklist.md'))
        assert {'assets/study.js','assets/schedule-sync.js','assets/brain.js','assets/wireless.js','assets/workspace.js'} <= set(names)
        assert all('assets/campus.'+ext in names for ext in ('html','css','js'))
        assert 'assets/native/platform-drafts.js' in names
    run(shutil.which('java'),'-jar',tools/'lib/apksigner.jar','verify','--verbose',apk)
    run(tools/'zipalign.exe','-c','-P','16','4',apk)
    report=dict(apk_sha256=hashlib.sha256(apk.read_bytes()).hexdigest(),package='cn.winnerclub.assistant.pilot',
                android_target=35,permissions=['RECEIVE_BOOT_COMPLETED','INTERNET','CAMERA','ACCESS_NETWORK_STATE','FOREGROUND_SERVICE','FOREGROUND_SERVICE_DATA_SYNC','POST_NOTIFICATIONS','USE_BIOMETRIC'],native_libraries=True,signature_verified=True,
                cleartext_disabled=True,debugging_disabled=True,backup_disabled=True,
                primary_device='iQOO Neo10 Pro+ / OriginOS 6 / Android 16',physical_device_tested=False)
    (apk.parent/'apk-verification.json').write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf-8')
    print(json.dumps(report,ensure_ascii=False))


if __name__=='__main__':
    parser=argparse.ArgumentParser();parser.add_argument('--apk',required=True);parser.add_argument('--sdk',required=True)
    args=parser.parse_args();verify(args.apk,args.sdk)
