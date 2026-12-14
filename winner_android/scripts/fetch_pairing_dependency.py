"""Fetch pinned ZXing core from Maven Central; verify immutable SHA-256 before use."""
import hashlib
from pathlib import Path
import urllib.request
ROOT=Path(__file__).resolve().parents[2]
URL='https://repo.maven.apache.org/maven2/com/google/zxing/core/3.5.3/core-3.5.3.jar'
SHA256='8d8064c1636fdaef7189dd9055c7d59950a8940a12f2293956446ec3c109fd82'
def fetch():
    folder=ROOT/'.validation/android-deps';folder.mkdir(parents=True,exist_ok=True);target=folder/'zxing-core-3.5.3.jar'
    if target.exists():
        if hashlib.sha256(target.read_bytes()).hexdigest()!=SHA256:raise ValueError('现有依赖哈希不符，不覆盖')
        return
    with urllib.request.urlopen(URL,timeout=40) as response:data=response.read(1024*1024)
    if hashlib.sha256(data).hexdigest()!=SHA256:raise ValueError('下载依赖哈希不符')
    with target.open('xb') as out:out.write(data)
if __name__=='__main__':fetch()
