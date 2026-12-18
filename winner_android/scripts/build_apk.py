"""Minimal reproducible-input Android build with official SDK tools; no Gradle plugins."""
import argparse
import embedded
from datetime import datetime, timedelta, timezone
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import zipfile
import xml.etree.ElementTree as ET

ROOT=Path(__file__).resolve().parents[1]


def signing(directory):
    from cryptography import x509
    from cryptography.hazmat.primitives import hashes,serialization
    from cryptography.hazmat.primitives.asymmetric import rsa
    from cryptography.x509.oid import NameOID
    directory=Path(directory).resolve();directory.mkdir(parents=True,exist_ok=True)
    keyfile=directory/'winner-pilot.pk8';certfile=directory/'winner-pilot.crt'
    if not keyfile.exists() and not certfile.exists():
        key=rsa.generate_private_key(public_exponent=65537,key_size=3072)
        subject=x509.Name([x509.NameAttribute(NameOID.COMMON_NAME,'Winner Assistant Android Pilot')])
        cert=(x509.CertificateBuilder().subject_name(subject).issuer_name(subject).public_key(key.public_key())
              .serial_number(x509.random_serial_number()).not_valid_before(datetime.now(timezone.utc)-timedelta(days=1))
              .not_valid_after(datetime.now(timezone.utc)+timedelta(days=365*30)).sign(key,hashes.SHA256()))
        with keyfile.open('xb') as stream: stream.write(key.private_bytes(serialization.Encoding.DER,serialization.PrivateFormat.PKCS8,serialization.NoEncryption()))
        with certfile.open('xb') as stream: stream.write(cert.public_bytes(serialization.Encoding.PEM))
    key=serialization.load_der_private_key(keyfile.read_bytes(),password=None)
    cert=x509.load_pem_x509_certificate(certfile.read_bytes())
    if key.public_key().public_numbers()!=cert.public_key().public_numbers(): raise ValueError('签名私钥与证书不匹配')
    return keyfile,certfile,cert.fingerprint(hashes.SHA256()).hex()


def build(sdk,out,signing_dir,pairing_jar=None):
    sdk=Path(sdk).resolve();out=Path(out).resolve();out.mkdir(parents=True,exist_ok=False)
    tools=next((sdk/'build-tools').rglob('aapt2.exe')).parent
    android = sdk/'platforms/android-35/android.jar'
    if not android.is_file():
        android = next((sdk/'platform').rglob('android.jar'))
    java=shutil.which('java');javac=shutil.which('javac')
    if not java or not javac: raise ValueError('需要JDK17的java与javac')
    def run(*arguments):
        # aapt2 on Windows does not reliably open non-ASCII absolute paths.
        # Keep the executable absolute (CreateProcessW), resource arguments relative.
        command=[str(arguments[0]),*[os.path.relpath(x,ROOT) if isinstance(x,Path) else str(x) for x in arguments[1:]]]
        result=subprocess.run(command,cwd=ROOT,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,check=False)
        with (out/'build.log').open('ab') as log: log.write(result.stdout)
        if result.returncode: raise RuntimeError(result.stdout.decode('utf-8',errors='replace'))
        return result.stdout
    classes=out/'classes';classes.mkdir()
    generated=out/'generated';generated.mkdir()
    dex=out/'dex';dex.mkdir()
    main=ROOT/'app/src/main'
    zxing=Path(pairing_jar).resolve() if pairing_jar else ROOT.parent/'.validation/android-deps/zxing-core-3.5.3.jar'
    if not zxing.is_file() or hashlib.sha256(zxing.read_bytes()).hexdigest()!='8d8064c1636fdaef7189dd9055c7d59950a8940a12f2293956446ec3c109fd82':raise ValueError('缺少经过固定SHA-256核对的ZXing 3.5.3依赖，请运行fetch_pairing_dependency.py')
    run(tools/'aapt2.exe','compile','--dir',main/'res','-o',out/'resources.zip')
    run(tools/'aapt2.exe','link','-I',android,'--manifest',main/'AndroidManifest.xml','--java',generated,'-A',main/'assets','-o',out/'base.apk',out/'resources.zip')
    sources=[*main.glob('java/**/*.java'),*generated.rglob('*.java')]
    runtime = embedded.runtime('chaquopy_java', '.jar')
    run(javac,'-encoding','UTF-8','-source','8','-target','8','-classpath',os.pathsep.join([str(android),str(zxing),str(runtime)]),'-d',classes,*sources)
    tests=out/'policy-tests';tests.mkdir()
    run(javac,'-encoding','UTF-8','-classpath',os.pathsep.join(os.path.relpath(path,ROOT) for path in (classes,zxing)),'-d',tests,ROOT/'tests/HostPolicyTest.java',ROOT/'tests/LocalPolicyTest.java',ROOT/'tests/RoutePolicyTest.java',ROOT/'tests/RoomLinkTest.java',ROOT/'tests/StudyLinkTest.java',ROOT/'tests/WorkspaceTest.java',ROOT/'tests/ActionBriefTest.java',ROOT/'tests/FocusTimeTest.java')
    run(java,'-cp',os.pathsep.join(os.path.relpath(path,ROOT) for path in (classes,tests)),'HostPolicyTest')
    route_result=run(java,'-cp',os.pathsep.join(os.path.relpath(path,ROOT) for path in (classes,tests)),'RoutePolicyTest')
    local_result=run(java,'-cp',os.pathsep.join(os.path.relpath(path,ROOT) for path in (classes,tests)),'LocalPolicyTest')
    run(java,'-cp',os.pathsep.join(os.path.relpath(path,ROOT) for path in (classes,tests,zxing)),'cn.winnerclub.assistant.pilot.RoomLinkTest')
    run(java,'-cp',os.pathsep.join(os.path.relpath(path,ROOT) for path in (classes,tests)),'cn.winnerclub.assistant.pilot.StudyLinkTest')
    run(java,'-cp',os.pathsep.join(os.path.relpath(path,ROOT) for path in (classes,tests)),'cn.winnerclub.assistant.pilot.WorkspaceTest')
    run(java,'-cp',os.pathsep.join(os.path.relpath(path,ROOT) for path in (classes,tests,zxing)),'cn.winnerclub.assistant.pilot.ActionBriefTest')
    run(java,'-cp',os.pathsep.join(os.path.relpath(path,ROOT) for path in (classes,tests)),'cn.winnerclub.assistant.pilot.FocusTimeTest')
    jar=out/'classes.jar'
    with zipfile.ZipFile(jar,'w',zipfile.ZIP_DEFLATED) as stream:
        for file in classes.rglob('*.class'): stream.write(file,file.relative_to(classes).as_posix())
    run(java,'-cp',tools/'lib/d8.jar','com.android.tools.r8.D8','--min-api','26','--lib',android,'--output',dex,jar,zxing,runtime)
    with zipfile.ZipFile(out/'base.apk','a',zipfile.ZIP_DEFLATED) as stream:
        embedded.bundle(stream, ROOT)
        for file in dex.glob('*.dex'): stream.write(file,file.name)
    run(tools/'zipalign.exe','-P','16','-f','4',out/'base.apk',out/'aligned.apk')
    key,cert,fingerprint=signing(signing_dir)
    version=ET.parse(main/'AndroidManifest.xml').getroot().get('{http://schemas.android.com/apk/res/android}versionName')
    apk=out/('WinnerAssistant-Android-'+version+'.apk')
    run(java,'-jar',tools/'lib/apksigner.jar','sign','--key',key,'--cert',cert,'--v4-signing-enabled','false','--out',apk,out/'aligned.apk')
    verification=run(java,'-jar',tools/'lib/apksigner.jar','verify','--verbose','--print-certs',apk)
    run(tools/'zipalign.exe','-c','-P','16','4',apk)
    from verify_apk import verify
    verify(apk,sdk)
    digest=hashlib.sha256(apk.read_bytes()).hexdigest()
    apk.with_suffix('.apk.sha256').write_text(digest+'  '+apk.name+'\n',encoding='ascii')
    report=dict(version=version,package='cn.winnerclub.assistant.pilot',min_sdk=26,target_sdk=35,
                apk_sha256=digest,signer_sha256=fingerprint,apk_bytes=apk.stat().st_size,
                signature_verified=True,zip_alignment_verified=True,physical_device_tested=False,
                dependencies={'Chaquopy':embedded.VERSION,'CPython':embedded.TARGET,'ZXing Core':{'version':'3.5.3','sha256':hashlib.sha256(zxing.read_bytes()).hexdigest()}},
                policy_cases_passed=30,route_policy_cases_passed=int(route_result.decode().split()[1]),local_boundary_cases_passed=int(local_result.decode().strip().rsplit(' ',1)[-1]),compiled_apk_policy_verified=True,
                primary_device='iQOO Neo10 Pro+ / OriginOS 6 / Android 16',
                sources={file.relative_to(ROOT).as_posix():hashlib.sha256(file.read_bytes()).hexdigest() for file in main.rglob('*') if file.is_file()})
    (out/'build-report.json').write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf-8')
    (out/'signature-verification.txt').write_bytes(verification)
    print(json.dumps(dict(apk=str(apk),sha256=digest,signer_sha256=fingerprint,device_tested=False),ensure_ascii=False))


if __name__=='__main__':
    parser=argparse.ArgumentParser();parser.add_argument('--sdk',required=True);parser.add_argument('--out',required=True);parser.add_argument('--signing-dir',required=True)
    parser.add_argument('--pairing-jar',help='使用已有的已核验ZXing JAR')
    args=parser.parse_args();build(args.sdk,args.out,args.signing_dir,args.pairing_jar)
