"""Phase A local host launcher. Importing this module never imports business services."""
import argparse
import errno
from contextlib import contextmanager, closing
from datetime import datetime, timezone
import ipaddress
import json
import logging
import os
from pathlib import Path
import secrets
import socket
import sqlite3
import sys
import tempfile
import time
import lan_network
from urllib.error import URLError

RESOURCE_ROOT = Path(getattr(sys, '_MEIPASS', Path(__file__).resolve().parent)).resolve()
BUILD = 'V2.4-Q-rc1'
FOLDERS = ('data', 'config', 'attachments', 'output', 'backups', 'logs', 'knowledge')


class LaunchError(ValueError):
    pass


def default_home():
    base = Path(os.environ.get('LOCALAPPDATA', Path.home()/'.local/share'))
    return (base/'WinnerAssistant').resolve()


def home_path(value=None):
    path = Path(value).expanduser() if value else default_home()
    if not path.is_absolute():
        raise LaunchError('数据根目录必须填写绝对路径，避免工作目录变化后切换数据。')
    path = path.resolve()
    if path == RESOURCE_ROOT or RESOURCE_ROOT in path.parents or path in RESOURCE_ROOT.parents:
        raise LaunchError('运行数据必须与程序资源目录分开，请选择独立数据目录。')
    for name in FOLDERS:
        if (path/name).resolve().parent != path:
            raise LaunchError(f'{name} 目录指向数据根目录之外，请检查链接或目录配置。')
    return path


def read_manifest(root):
    try:
        data = json.loads((root/'runtime.json').read_text(encoding='utf-8'))
    except (OSError, ValueError) as exc:
        raise LaunchError('数据目录尚未初始化或 runtime.json 无效；已有数据请勿重新初始化，先核对恢复来源。') from exc
    if data.get('schema') != 1 or not isinstance(data.get('home_id'), str) or not data['home_id']:
        raise LaunchError('不支持的数据目录格式。')
    port_number(data.get('port'))
    return data


def port_number(value):
    if isinstance(value, bool) or not isinstance(value, int) or not 1 <= value <= 65535:
        raise LaunchError('端口必须是1—65535之间的整数。')
    return value


def atomic_json(path, data):
    fd, temp = tempfile.mkstemp(prefix=path.name+'.', dir=path.parent)
    try:
        with os.fdopen(fd, 'w', encoding='utf-8') as stream:
            json.dump(data, stream, ensure_ascii=False, indent=2)
            stream.flush()
            os.fsync(stream.fileno())
        os.replace(temp, path)
    finally:
        if os.path.exists(temp): os.unlink(temp)


def clean_template(value):
    if isinstance(value, dict):
        return {k: '' if k.lower() in {'api_key','password','secret','token','access_token'} else clean_template(v) for k,v in value.items()}
    if isinstance(value, list): return [clean_template(v) for v in value]
    return value


def initialize(root, port=8080):
    port_number(port)
    # A new empty directory is explicit; never import bundled data/users/credentials.
    if root.exists() and any(root.iterdir()):
        raise LaunchError('目标目录不是空目录，已拒绝初始化，原有文件不会覆盖。')
    template = RESOURCE_ROOT/'config/settings.json'
    settings = clean_template(json.loads(template.read_text(encoding='utf-8')))
    root.mkdir(parents=True, exist_ok=True)
    for name in FOLDERS: (root/name).mkdir()
    atomic_json(root/'config/settings.json', settings)
    atomic_json(root/'runtime.json', dict(schema=1, home_id=secrets.token_hex(16), port=port, created_at=datetime.now(timezone.utc).isoformat(), mode='new-empty'))
    return dict(initialized=True, home=str(root), message='独立空数据目录已准备；没有复制旧数据或创建管理员，首次 start 才创建本机管理员。')


@contextmanager
def instance_lock(root):
    stream = open(root/'.winner.lock', 'a+b')
    acquired = False
    try:
        stream.seek(0, 2)
        if stream.tell() == 0: stream.write(b'\0'); stream.flush()
        stream.seek(0)
        try:
            if os.name == 'nt':
                import msvcrt
                msvcrt.locking(stream.fileno(), msvcrt.LK_NBLCK, 1)
            else:
                import fcntl
                fcntl.flock(stream.fileno(), fcntl.LOCK_EX | fcntl.LOCK_NB)
            acquired = True
        except OSError as exc:
            raise LaunchError('这份数据目录已有程序运行，禁止重复启动。请使用 status 查看状态。') from exc
        yield
    finally:
        if acquired:
            stream.seek(0)
            if os.name == 'nt':
                import msvcrt
                msvcrt.locking(stream.fileno(), msvcrt.LK_UNLCK, 1)
            else:
                import fcntl
                fcntl.flock(stream.fileno(), fcntl.LOCK_UN)
        stream.close()


def preflight(root):
    manifest = read_manifest(root)
    lan_network.normalize(manifest.get('network',{}),manifest['port'])
    for name in FOLDERS:
        if not (root/name).is_dir(): raise LaunchError(f'缺少运行目录 {name}，请核对备份或配置，不自动创建替代目录。')
    try:
        settings = json.loads((root/'config/settings.json').read_text(encoding='utf-8'))
        if not isinstance(settings, dict): raise ValueError()
    except (OSError, ValueError) as exc:
        raise LaunchError('运行配置 settings.json 缺失或无效，已停止。') from exc
    web = RESOURCE_ROOT/'v2.0'
    if not (web/'index.html').is_file(): web = RESOURCE_ROOT/'web'
    if not (web/'index.html').is_file(): raise LaunchError('程序网页资源缺失，不能启动。')
    database = root/'data/winner_club.db'
    if manifest.get('database_expected'):
        if not database.is_file(): raise LaunchError('曾运行的数据目录缺少数据库，已阻止创建替代空库；请检查备份和路径。')
        try:
            with closing(sqlite3.connect(database.as_uri()+'?mode=ro',uri=True)) as conn:
                if conn.execute('PRAGMA quick_check').fetchone()[0] != 'ok': raise ValueError()
                row=conn.execute("SELECT payload FROM blobs WHERE name='users'").fetchone()
                users=json.loads(row[0]) if row else None
                if not isinstance(users,dict) or not users: raise ValueError()
                for key,user in users.items():
                    if not isinstance(user,dict) or user.get('username') != key: raise ValueError()
                    if not all(isinstance(user.get(field),str) and user[field] for field in ('password_hash','salt','role')): raise ValueError()
        except (sqlite3.Error,ValueError) as exc:
            raise LaunchError('数据库或用户记录校验失败，已停止，不能通过新建管理员掩盖问题。') from exc
    elif database.exists() or any((root/'data').iterdir()):
        raise LaunchError('未启用的数据目录出现已有数据；请走迁移核验流程，不能直接导入或替换。')
    return manifest, web


def configure_environment(root, web, host='127.0.0.1'):
    # Override inherited service paths together, before importing core/__init__.py.
    paths = {**{name.upper():root/name for name in FOLDERS}, 'BACKUP':root/'backups', 'WEB':web}
    for key, path in paths.items(): os.environ[f'WINNER_AGENT_{key}_DIR'] = str(path)
    os.environ['WINNER_AGENT_LOCAL_HOME'] = str(root)
    os.environ['WINNER_AGENT_HOST'] = host


def configure_network(root,args):
    with instance_lock(root):
        manifest=read_manifest(root)
        port=port_number(args.port if args.port is not None else manifest['port'])
        network=lan_network.normalize(dict(mode=args.mode,address=args.address,client_networks=args.client_network or [],cert=args.cert,key=args.key,ca=args.ca,additional_addresses=getattr(args,'additional_address',None) or []),port)
        lan_network.tls_context(network)
        manifest.update(network=network,port=port)
        atomic_json(root/'runtime.json',manifest)
        return dict(configured=True,mode=network['mode'],url=network['origins'][0],message='配置已保存；未修改防火墙或安装证书。主机须具有此地址，成员设备须信任证书签发者。')


def probe_opener(network):
    # Only the selected transport is needed. Avoid loading unrelated system CA
    # stores for a loopback HTTP probe in frozen Windows builds. No proxies or redirects.
    from urllib.request import OpenerDirector,HTTPHandler,HTTPSHandler,HTTPDefaultErrorHandler,HTTPErrorProcessor
    opener=OpenerDirector()
    opener.add_handler(HTTPDefaultErrorHandler())
    opener.add_handler(HTTPErrorProcessor())
    opener.add_handler(HTTPSHandler(context=lan_network.client_context(network)) if network['mode']!='local' else HTTPHandler())
    return opener


def status(root):
    read_manifest(root)
    try:
        with instance_lock(root): return dict(running=False, message='服务未运行。')
    except LaunchError:
        pass
    probe_stage='read-state'
    try:
        state=json.loads((root/'running.json').read_text(encoding='utf-8'))
        probe_stage='network-policy'
        network=lan_network.normalize(state.get('network',{}),port_number(state['port']))
        from urllib.request import Request
        probe_stage='health-request'
        unavailable=state.get('unavailable_addresses',[])
        origins=[origin for origin in network['origins'] if lan_network.urlsplit(origin).hostname not in unavailable]
        opener=probe_opener(network)
        failure=ValueError('没有可检查的监听地址')
        for origin in origins:
            request=Request(origin+'/__winner_local_health',headers={'X-Winner-Local-Probe':state['instance_id']})
            try:
                with opener.open(request,timeout=2) as response:
                    data=json.load(response)
                if data.get('instance_id') != state['instance_id'] or not data.get('ready'):
                    raise ValueError('主机实例不匹配')
            except (OSError, ValueError) as exc:
                failure=exc
                continue
            return dict(running=True,ready=True,url=origin,mode=network['mode'],
                        launcher=data.get('launcher'),pid=state.get('pid'),
                        listening_origins=origins,unavailable_addresses=unavailable)
        raise failure
    except (OSError, ValueError, KeyError, URLError) as exc:
        return dict(running=True, ready=False, probe_stage=probe_stage,error_type=type(exc).__name__,error_code=getattr(exc,'code',None),error_file=Path(exc.filename).name if getattr(exc,'filename',None) else None,message='程序持有数据锁，但尚未就绪或健康检查失败；请查看主机控制台与日志。')


def stop(root):
    info=status(root)
    if not info.get('running'): return dict(stopped=True,message='服务已停止。')
    if not info.get('ready'): raise LaunchError('实例健康检查失败，拒绝按PID结束程序；请查看原控制台。')
    state=json.loads((root/'running.json').read_text(encoding='utf-8'))
    network=lan_network.normalize(state.get('network',{}),state['port'])
    from urllib.request import Request
    request=Request(info['url']+'/__winner_local_stop',data=b'',headers={'X-Winner-Local-Probe':state['instance_id']})
    with probe_opener(network).open(request,timeout=3) as response: json.load(response)
    for _ in range(150):
        try:
            with instance_lock(root): return dict(stopped=True,message='服务已停止，数据锁已释放。')
        except LaunchError: time.sleep(.1)
    return dict(stopped=False,message='停止请求已受理，仍在等待正在执行的请求退出；请勿断电或强杀进程。')


def diagnose(root):
    checks={}
    try: preflight(root); checks['preflight']='ok'
    except (ValueError,OSError,sqlite3.Error): checks['preflight']='failed，请在本机运行check查看详情'
    try: checks['service']=status(root)
    except (ValueError,OSError): checks['service']={'ready':False,'message':'目录或状态文件不可用'}
    try:
        network=read_manifest(root).get('network',{})
        candidates={row['address'] for row in lan_network.candidate_addresses(True)}
        checks['routes']=[dict(address=a,adapter_present=network.get('mode','local')=='local' or a in candidates,kind='local' if network.get('mode','local')=='local' else 'vpn' if __import__('ipaddress').ip_address(a) in lan_network.OVERLAY else 'lan') for a in [network.get('address','127.0.0.1'),*network.get('additional_addresses',[])]]
        state=root/'logs/supervisor-status.json'
        if state.is_file():checks['supervisor']=json.loads(state.read_text(encoding='utf8'))
    except (OSError,ValueError,KeyError):pass
    # Do not copy settings, users, logs, instance tokens or environment variables.
    backup={}
    try:
        item=json.loads((root/'backup-status.json').read_text(encoding='utf-8'))
        backup={key:item[key] for key in ('last_backup_at','backup_sha256') if key in item}
    except (ValueError,OSError): pass
    return dict(launcher=BUILD,platform=sys.platform,checks=checks,backup=backup,note='不包含配置正文、日志、账号或密钥；主机睡眠/关机期间成员无法访问。')


def bind_error(error,address,port):
    code=getattr(error,'winerror',None) or error.errno
    if code in (errno.EADDRNOTAVAIL,10049):
        return LaunchError(f'配置的主机IP {address} 当前不在本机网卡上，可能切换了网络或DHCP地址已变化。请运行 addresses 核对当前WLAN地址，并更新服务器证书和LAN配置；端口 {port} 不一定被占用。业务模块尚未加载。')
    if code in (errno.EADDRINUSE,10048):
        return LaunchError(f'监听地址 {address}:{port} 已被占用；请先核对占用进程，或选择其他端口。业务模块尚未加载。')
    if code in (errno.EACCES,errno.EPERM,10013):
        return LaunchError(f'Windows拒绝绑定 {address}:{port}，可能是端口保留或访问限制；请核对系统设置。业务模块尚未加载。')
    return LaunchError(f'无法绑定 {address}:{port}（系统错误 {code}）；业务模块尚未加载，请核对地址与端口。')


def start(root, port=None):
    manifest, web = preflight(root)
    port=port_number(port if port is not None else manifest['port'])
    network=lan_network.normalize(manifest.get('network',{}),port)
    tls=lan_network.tls_context(network)
    if 'core' in sys.modules:
        raise LaunchError('当前进程已加载业务数据，请使用独立启动进程，避免跨目录复用旧实例。')
    with instance_lock(root):
        reserved=None
        sockets=[];servers=[];threads=[];unavailable=[]
        server=None
        maintenance=None
        state_written=False
        try:
            for address in [network['address'],*network.get('additional_addresses',[])]:
                reserved=socket.socket(socket.AF_INET,socket.SOCK_STREAM)
                if os.name=='nt':reserved.setsockopt(socket.SOL_SOCKET,socket.SO_EXCLUSIVEADDRUSE,1)
                try:reserved.bind((address,port))
                except OSError as exc:
                    reserved.close()
                    if network['mode']=='vpn' and (getattr(exc,'winerror',None)==10049 or exc.errno==errno.EADDRNOTAVAIL):
                        unavailable.append(address);continue
                    raise bind_error(exc,address,port) from exc
                sockets.append((address,reserved))
            if not sockets:raise LaunchError('全部主机地址均不在当前网卡；请检查VPN连接和局域网地址。')
            configure_environment(root,web,sockets[0][0])
            logging.basicConfig(filename=root/'logs/launcher.log',level=logging.INFO,format='%(asctime)s %(levelname)s %(message)s',encoding='utf-8')
            manifest['database_expected'] = True
            atomic_json(root/'runtime.json',manifest)
            # Contain legacy relative paths without writing inside the program directory.
            os.chdir(root)
            sys.path.insert(0,str(RESOURCE_ROOT))
            from web_server import AgentHandler
            from http_security import ALLOWED_ORIGINS, BoundedHTTPServer
            from mobile_pairing import PairingStore, handle as handle_mobile
            mobile=PairingStore(root) if network['mode']!='local' else None
            ALLOWED_ORIGINS.clear()
            ALLOWED_ORIGINS.update(network['origins'])
            instance=secrets.token_hex(16)
            class LocalHandler(AgentHandler):
                def permit(self):
                    if not lan_network.host_allowed(self.headers.get('Host',''),network):
                        self._send_json({'success':False,'message':'访问地址不匹配，请使用主机展示的地址。'},403);return False
                    origin=self.headers.get('Origin','')
                    if origin and origin not in network['origins']:
                        self._send_json({'success':False,'message':'来源不受支持'},403);return False
                    return True

                def do_GET(self):
                    if not self.permit(): return
                    if mobile and self.path.startswith('/api/mobile/'):
                        handle_mobile(self,mobile,self.path);return
                    if self.path == '/__winner_local_health':
                        if network['mode']!='local' and self.headers.get('X-Winner-Local-Probe')!=instance:
                            self._send_json({'success':False},403); return
                        self._send_json(dict(ready=True,instance_id=instance,launcher=BUILD)); return
                    if self.path == '/api/local-network-info':
                        self._send_json(dict(success=True,mode=network['mode'],secure=network['scheme']=='https',launcher=BUILD));return
                    super().do_GET()

                def do_POST(self):
                    if not self.permit(): return
                    if mobile and self.path.startswith('/api/mobile/'):
                        handle_mobile(self,mobile,self.path);return
                    if self.path == '/__winner_local_stop':
                        if self.client_address[0] not in ('127.0.0.1','::1',network['address'],*network.get('additional_addresses',[])) or not secrets.compare_digest(self.headers.get('X-Winner-Local-Probe',''),instance):
                            self._send_json({'success':False},403);return
                        self._send_json({'success':True,'message':'等待已有请求完成后停止。'})
                        import threading
                        threading.Thread(target=lambda:[item.shutdown() for item in servers],daemon=True).start()
                        return
                    super().do_POST()

                def do_OPTIONS(self):
                    if not self.permit():return
                    self.send_response(204)
                    self.send_header('Access-Control-Allow-Origin',self.headers.get('Origin') or network['origins'][0])
                    self.send_header('Access-Control-Allow-Headers','Content-Type, Authorization')
                    self.send_header('Access-Control-Allow-Methods','GET, POST, OPTIONS')
                    self.send_header('Vary','Origin')
                    self.end_headers()

            class NetworkServer(BoundedHTTPServer):
                daemon_threads=False
                block_on_close=True
                def get_request(self):
                    request,address=self.socket.accept()
                    request.settimeout(10)
                    if tls: request=tls.wrap_socket(request,server_side=True,do_handshake_on_connect=False)
                    return request,address

                def verify_request(self,request,address):
                    return lan_network.peer_allowed(address[0],network)

                def finish_request(self,request,address):
                    if tls: request.do_handshake()
                    super().finish_request(request,address)

            for address,reserved in sockets:
                item=NetworkServer((address,port),LocalHandler,bind_and_activate=False)
                item.socket.close();item.socket=reserved
                item.server_name='localhost';item.server_port=port
                item.server_activate();servers.append(item)
            server=servers[0]
            active_origins=[lan_network.origin_url(network['scheme'],address,port) for address,_ in sockets]
            active_network=dict(network,origins=active_origins,address=sockets[0][0])
            if network['mode']=='vpn':active_network['additional_addresses']=[address for address,_ in sockets[1:]]
            atomic_json(root/'running.json',dict(pid=os.getpid(),port=port,instance_id=instance,network=active_network,unavailable_addresses=unavailable))
            import threading
            for item in servers[1:]:
                thread=threading.Thread(target=item.serve_forever,daemon=True);thread.start();threads.append(thread)
            state_written=True
            from expiry_worker import ExpiryWorker
            from web_server import governance
            maintenance=ExpiryWorker(governance)
            maintenance.start()
            logging.info('local service started port=%s',port)
            print(f"Winner {BUILD} · {network['mode']}\n数据目录: {root}\n访问地址: {network['origins'][0]}\n允许来源: {', '.join(network['origins'])}\n按 Ctrl+C 停止。未自动修改防火墙或证书信任。",flush=True)
            server.serve_forever()
        except KeyboardInterrupt:
            print('服务已停止。',flush=True)
        except LaunchError:
            raise
        except Exception:
            logging.exception('local startup/service failed')
            raise
        finally:
            if maintenance: maintenance.stop()
            for item in servers[1:1+len(threads)]:item.shutdown()
            for thread in threads:thread.join(timeout=3)
            for item in servers:item.server_close()
            for _,sock in sockets:sock.close()
            if state_written: (root/'running.json').unlink(missing_ok=True)


def main(argv=None):
    parser=argparse.ArgumentParser(description='Winner本地启动工具：显式新建独立数据目录，或检查/启动已准备目录。')
    parser.add_argument('command',choices=['init','check','start','stop','status','diagnose','addresses','network'])
    parser.add_argument('--home',help='绝对路径；默认当前用户本地应用数据下的WinnerAssistant')
    parser.add_argument('--port',type=int,help='init设置默认端口，start临时覆盖端口')
    parser.add_argument('--mode',choices=['local','lan','vpn'])
    parser.add_argument('--include-vpn',action='store_true',help='addresses包含100.64/10虚拟网卡候选')
    parser.add_argument('--additional-address',action='append',help='VPN模式同主机额外监听地址，最多3个')
    parser.add_argument('--address',help='明确选择的主机私网IPv4地址')
    parser.add_argument('--client-network',action='append',help='允许成员接入的CIDR网段，可重复')
    parser.add_argument('--cert',help='PEM服务器证书或完整证书链')
    parser.add_argument('--key',help='PEM服务器私钥')
    parser.add_argument('--ca',help='私有CA公钥证书，用于本机健康检查，非CA私钥')
    args=parser.parse_args(argv)
    try:
        root=home_path(args.home)
        if args.command=='addresses': result=dict(candidates=lan_network.candidate_addresses(args.include_vpn),note='仅为候选列表；请核对真实Wi-Fi/有线网卡、网段与校园网互访策略，不自动选择VPN或虚拟网卡。')
        elif args.command=='network':
            if not args.mode: raise LaunchError('network命令须明确指定--mode local、lan或vpn。')
            result=configure_network(root,args)
        elif args.command=='init': result=initialize(root,args.port if args.port is not None else 8080)
        elif args.command=='check':
            manifest,web=preflight(root)
            network=lan_network.normalize(manifest.get('network',{}),manifest['port'])
            lan_network.tls_context(network)
            result=dict(valid=True,home=str(root),web=str(web),port=manifest['port'],mode=network['mode'],url=network['origins'][0],database_exists=(root/'data/winner_club.db').is_file(),backup_reminder='请核对 backup-status.json 的最近备份时间；迁移、升级及每次重要活动后执行 local_backup.py create，并独立保管口令。',note='检查不导入业务模块、不创建数据库或账号；实际地址绑定在start时验证。')
        elif args.command=='status': result=status(root)
        elif args.command=='stop': result=stop(root)
        elif args.command=='diagnose': result=diagnose(root)
        else: start(root,args.port); return 0
        print(json.dumps(result,ensure_ascii=False,indent=2),flush=True)
        return 0
    except (LaunchError,OSError,ValueError,RuntimeError,ImportError) as exc:
        print(f'操作失败: {exc}',file=sys.stderr,flush=True)
        return 2


if __name__=='__main__': sys.exit(main())
