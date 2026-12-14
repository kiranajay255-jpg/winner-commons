"""Explicit LAN policy and TLS validation, with no business-module side effects."""
import ipaddress
import json
import os
from pathlib import Path
import socket
import ssl
import subprocess
from urllib.parse import urlsplit

PRIVATE = tuple(ipaddress.ip_network(x) for x in ('10.0.0.0/8','172.16.0.0/12','192.168.0.0/16'))
OVERLAY = ipaddress.ip_network('100.64.0.0/10')


def connection_address(value, vpn=False):
    if vpn:
        try:
            address=ipaddress.IPv4Address(value)
            if address in OVERLAY:return str(address)
        except ipaddress.AddressValueError:pass
    return lan_address(value)


def origin_url(scheme,address,port):
    suffix='' if (scheme,port) in {('http',80),('https',443)} else f':{port}'
    return f'{scheme}://{address}{suffix}'


def lan_address(value):
    try: address=ipaddress.IPv4Address(value)
    except ipaddress.AddressValueError as exc: raise ValueError('请选择实际网卡的IPv4局域网地址。') from exc
    if not any(address in network for network in PRIVATE):
        raise ValueError('局域网模式仅接受10、172.16—31或192.168私网地址，不接受公网、通配或回环地址。')
    return str(address)


def candidate_addresses(include_vpn=False):
    rows=[]
    if os.name=='nt':
        try:
            result=subprocess.run(['powershell.exe','-NoProfile','-NonInteractive','-Command',
                '[Console]::OutputEncoding=[Text.UTF8Encoding]::new($false); Get-NetIPAddress -AddressFamily IPv4 | Select-Object IPAddress,InterfaceAlias,PrefixLength | ConvertTo-Json -Compress'],capture_output=True,text=True,encoding='utf-8',errors='replace',timeout=10)
            found=json.loads(result.stdout) if result.returncode==0 and result.stdout and result.stdout.strip() else []
            for row in found if isinstance(found,list) else [found]:
                try: rows.append(dict(address=connection_address(row['IPAddress'],include_vpn),interface=row['InterfaceAlias'],prefix=row['PrefixLength']))
                except (ValueError,KeyError): pass
        except (OSError,ValueError,subprocess.TimeoutExpired): pass
    if not rows:
        try:
            for info in socket.getaddrinfo(socket.gethostname(),None,socket.AF_INET):
                try:
                    address=connection_address(info[4][0],include_vpn)
                    if not any(r['address']==address for r in rows): rows.append(dict(address=address,interface='主机名解析候选，需人工核对',prefix=None))
                except ValueError: pass
        except OSError: pass
    return rows


def normalize(network,port):
    if not isinstance(network,dict): raise ValueError('network配置必须是对象。')
    if network.get('mode','local')=='local':
        return dict(mode='local',address='127.0.0.1',port=port,scheme='http',client_networks=[],origins=[origin_url('http','127.0.0.1',port),origin_url('http','localhost',port)])
    mode=network.get('mode')
    if mode not in ('lan','vpn'): raise ValueError('网络模式只能为local、lan或vpn。')
    address=connection_address(network.get('address',''),mode=='vpn')
    additional=network.get('additional_addresses',[])
    if not isinstance(additional,list) or len(additional)>3 or (additional and mode!='vpn'):raise ValueError('仅VPN模式可增加最多3个明确监听地址')
    addresses=list(dict.fromkeys([address,*[connection_address(x,True) for x in additional]]))
    entries=network.get('client_networks',[])
    if not isinstance(entries,list) or not entries or len(entries)>16: raise ValueError('请明确填写允许接入的局域网CIDR网段。')
    networks=[]
    for entry in entries:
        n=ipaddress.ip_network(entry,strict=True)
        if n.version!=4 or not any(n.subnet_of(p) for p in (*PRIVATE,*((OVERLAY,) if mode=='vpn' else ()))): raise ValueError('允许网段必须是明确的私网或VPN IPv4网段。')
        if n.subnet_of(OVERLAY) and n.prefixlen<24:raise ValueError('VPN授权网段不得大于/24；优先逐设备填写/32')
        networks.append(n)
    if not all(any(ipaddress.ip_address(a) in n for n in networks) for a in addresses): raise ValueError('允许网段须包含全部选定主机地址。')
    row=dict(mode=mode,address=address,port=port,scheme='https',client_networks=[str(n) for n in networks],origins=[origin_url('https',a,port) for a in addresses])
    if mode=='vpn':row['additional_addresses']=addresses[1:]
    for key in ('cert','key','ca'):
        value=network.get(key,'')
        if key=='ca' and not value: row[key]='';continue
        if not isinstance(value,str) or not Path(value).is_absolute() or not Path(value).is_file(): raise ValueError(f'{key}须指向现有证书/私钥文件的绝对路径。')
        row[key]=str(Path(value).resolve())
    return row


def client_context(network):
    return ssl.create_default_context(cafile=network.get('ca') or None)


def tls_context(network):
    if network['mode']=='local': return None
    try:
        server=ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    except FileNotFoundError as exc:
        raise ValueError('TLS运行时证书资源缺失，请重新解压完整的Windows便携包；保留已有数据目录和主机证书，不要重新初始化。') from exc
    server.minimum_version=ssl.TLSVersion.TLSv1_2
    server.load_cert_chain(network['cert'],network['key'])
    # Real certificate/hostname/expiry verification without opening a network listener.
    client=client_context(network)
    ci,co,si,so=ssl.MemoryBIO(),ssl.MemoryBIO(),ssl.MemoryBIO(),ssl.MemoryBIO()
    c=client.wrap_bio(ci,co,server_side=False,server_hostname=network['address'])
    s=server.wrap_bio(si,so,server_side=True)
    done_c=done_s=False
    for _ in range(20):
        try: c.do_handshake();done_c=True
        except ssl.SSLWantReadError: pass
        data=co.read()
        if data: si.write(data)
        try: s.do_handshake();done_s=True
        except ssl.SSLWantReadError: pass
        data=so.read()
        if data: ci.write(data)
        if done_c and done_s:
            if not network.get('additional_addresses'):return server
            # Validate the certificate SAN for every explicitly advertised route.
            from cryptography import x509
            cert=x509.load_pem_x509_certificate(Path(network['cert']).read_bytes())
            names=cert.extensions.get_extension_for_class(x509.SubjectAlternativeName).value.get_values_for_type(x509.IPAddress)
            if any(ipaddress.ip_address(a) not in names for a in network.get('additional_addresses',[])):raise ValueError('证书不包含全部备用连接地址')
            return server
    raise ValueError('TLS握手校验未完成。')


def peer_allowed(peer,network):
    try: address=ipaddress.ip_address(peer)
    except ValueError: return False
    if address.is_loopback: return True
    return network['mode'] in ('lan','vpn') and any(address in ipaddress.ip_network(n) for n in network['client_networks'])


def host_allowed(host,network):
    return host in {urlsplit(origin).netloc for origin in network['origins']}
