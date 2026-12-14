"""Generate certificate FILES only. Never installs a root CA or changes system trust."""
import argparse
from datetime import datetime,timedelta,timezone
import ipaddress
import os
from pathlib import Path
import sys
sys.path.insert(0,str(Path(__file__).resolve().parents[1]))
from lan_network import lan_address, connection_address


def generate(address,output,reuse_ca=None,additional_addresses=None,vpn=False):
    address=connection_address(address,vpn)
    addresses=list(dict.fromkeys([address,*[connection_address(x,vpn) for x in (additional_addresses or [])]]))
    if len(addresses)>4:raise ValueError('最多签发4个明确主机地址')
    output=Path(output).expanduser()
    if not output.is_absolute(): raise ValueError('证书目录须为绝对路径。')
    if output.exists() and any(output.iterdir()): raise ValueError('证书目录非空，拒绝覆盖。')
    from cryptography import x509
    from cryptography.hazmat.primitives import hashes,serialization
    from cryptography.hazmat.primitives.asymmetric import rsa
    from cryptography.x509.oid import NameOID,ExtendedKeyUsageOID
    now=datetime.now(timezone.utc)
    server_key=rsa.generate_private_key(public_exponent=65537,key_size=2048)
    if reuse_ca:
        source=Path(reuse_ca).expanduser()
        if not source.is_absolute(): raise ValueError('复用CA目录须为绝对路径。')
        ca_bytes=(source/'ca.crt').read_bytes()
        ca=x509.load_pem_x509_certificate(ca_bytes)
        ca_key=serialization.load_pem_private_key((source/'ca-private.pem').read_bytes(),password=None)
        if ca.public_key().public_bytes(serialization.Encoding.DER,serialization.PublicFormat.SubjectPublicKeyInfo)!=ca_key.public_key().public_bytes(serialization.Encoding.DER,serialization.PublicFormat.SubjectPublicKeyInfo):
            raise ValueError('原CA证书与私钥不匹配，拒绝签发。')
        try:
            if not ca.extensions.get_extension_for_class(x509.BasicConstraints).value.ca or not ca.extensions.get_extension_for_class(x509.KeyUsage).value.key_cert_sign:
                raise ValueError('该证书没有CA签发权限。')
        except x509.ExtensionNotFound as exc: raise ValueError('CA约束缺失，拒绝签发。') from exc
        if not ca.not_valid_before_utc <= now < ca.not_valid_after_utc-timedelta(days=1):
            raise ValueError('原CA尚未生效、已过期或剩余有效期不足1天。')
        issuer=ca.subject
    else:
        ca_key=rsa.generate_private_key(public_exponent=65537,key_size=2048)
        issuer=x509.Name([x509.NameAttribute(NameOID.COMMON_NAME,'Winner LAN private CA '+os.urandom(4).hex())])
        ca=(x509.CertificateBuilder().subject_name(issuer).issuer_name(issuer).public_key(ca_key.public_key()).serial_number(x509.random_serial_number())
            .not_valid_before(now-timedelta(minutes=5)).not_valid_after(now+timedelta(days=365))
            .add_extension(x509.BasicConstraints(ca=True,path_length=0),critical=True)
            .add_extension(x509.SubjectKeyIdentifier.from_public_key(ca_key.public_key()),critical=False)
            .add_extension(x509.KeyUsage(digital_signature=True,key_encipherment=False,content_commitment=False,data_encipherment=False,key_agreement=False,key_cert_sign=True,crl_sign=True,encipher_only=None,decipher_only=None),critical=True)
            .sign(ca_key,hashes.SHA256()))
        ca_bytes=ca.public_bytes(serialization.Encoding.PEM)
    subject=x509.Name([x509.NameAttribute(NameOID.COMMON_NAME,'Winner LAN host')])
    cert=(x509.CertificateBuilder().subject_name(subject).issuer_name(issuer).public_key(server_key.public_key()).serial_number(x509.random_serial_number())
        .not_valid_before(max(now-timedelta(minutes=5),ca.not_valid_before_utc)).not_valid_after(min(now+timedelta(days=90),ca.not_valid_after_utc))
        .add_extension(x509.BasicConstraints(ca=False,path_length=None),critical=True)
        .add_extension(x509.SubjectAlternativeName([x509.IPAddress(ipaddress.ip_address(a)) for a in addresses]),critical=False)
        .add_extension(x509.ExtendedKeyUsage([ExtendedKeyUsageOID.SERVER_AUTH]),critical=False)
        .add_extension(x509.AuthorityKeyIdentifier.from_issuer_public_key(ca_key.public_key()),critical=False)
        .add_extension(x509.KeyUsage(digital_signature=True,key_encipherment=True,content_commitment=False,data_encipherment=False,key_agreement=False,key_cert_sign=False,crl_sign=False,encipher_only=None,decipher_only=None),critical=True)
        .sign(ca_key,hashes.SHA256()))
    output.mkdir(parents=True,exist_ok=True,mode=0o700)
    keys=[('server-key.pem',server_key)]
    if not reuse_ca: keys.insert(0,('ca-private.pem',ca_key))
    for name,key in keys:
        with open(output/name,'xb') as stream:
            stream.write(key.private_bytes(serialization.Encoding.PEM,serialization.PrivateFormat.PKCS8,serialization.NoEncryption()))
        os.chmod(output/name,0o600)
    (output/'ca.crt').write_bytes(ca_bytes)
    (output/'server.crt').write_bytes(cert.public_bytes(serialization.Encoding.PEM))
    return dict(mode='lan',address=address,cert=str(output/'server.crt'),key=str(output/'server-key.pem'),ca=str(output/'ca.crt'))


def main():
    parser=argparse.ArgumentParser(description='生成本机LAN证书文件，不安装信任、不自动开放网络。')
    parser.add_argument('--address',required=True)
    parser.add_argument('--out',required=True)
    parser.add_argument('--reuse-ca',help='原CA目录（含ca.crt和ca-private.pem）；保留信任根，仅签发新地址证书')
    parser.add_argument('--vpn',action='store_true',help='显式允许100.64/10组网地址')
    parser.add_argument('--additional-address',action='append',help='同一主机备用LAN/VPN地址，最多3个')
    args=parser.parse_args()
    try:
        row=generate(args.address,args.out,args.reuse_ca,args.additional_address,args.vpn)
        print('证书文件已生成：'+str(Path(args.out).resolve()))
        print('只把 ca.crt 提供给经授权的成员设备确认并安装信任；不要分发私钥。')
        print('server.crt有效期最长90天，且不超过CA有效期；地址变化须重新签发。没有更改任何设备的证书信任。')
        return 0
    except ImportError:
        print('生成工具需要cryptography。也可使用现有受信任证书；启动器本身不需要此依赖。',file=sys.stderr);return 2
    except (OSError,ValueError) as exc:
        print('生成失败：'+str(exc),file=sys.stderr);return 2


if __name__=='__main__':sys.exit(main())
