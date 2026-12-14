"""Desktop connection wizard. Network writes happen only after '开启手机连接'."""
import argparse
from datetime import datetime
import ipaddress
import json
import os
from pathlib import Path
import queue
import shutil
import subprocess
import sys
import threading
import time
import local_launcher as launcher
from mobile_pairing import PairingStore,qr_image

def host_command(*args):
    return [sys.executable,*args] if getattr(sys,'frozen',False) else [sys.executable,str(Path(__file__).with_name('host_cli.py')),*args]

def prepare(root,address,prefix,port,vpn_address=None,vpn_clients=None):
    root=launcher.home_path(str(root));manifest,_=launcher.preflight(root)
    if not manifest.get('database_expected') or not (root/'data/winner_club.db').is_file():raise ValueError('请选择已有账号和数据库的原运行目录；连接向导不会初始化空系统或创建替代管理员')
    candidates=launcher.lan_network.candidate_addresses()
    if not any(r['address']==address and r.get('prefix')==prefix for r in candidates):raise ValueError('网卡地址已变化，请刷新后选择实际网卡')
    clients=[]
    if vpn_address:
        vpn_address=launcher.lan_network.connection_address(vpn_address,True)
        if vpn_address==address or not any(r['address']==vpn_address for r in launcher.lan_network.candidate_addresses(True)):raise ValueError('VPN地址必须是当前另一张实际网卡地址')
        for item in vpn_clients or []:
            value=launcher.lan_network.connection_address(item,True)
            clients.append(str(ipaddress.ip_network(value+'/32')))
        if not clients:raise ValueError('请逐一填写已授权成员设备的VPN IPv4地址')
    guard=root/'logs/phone-connect'
    guard.mkdir(exist_ok=True)
    with launcher.instance_lock(guard):
        return apply_connection(root,address,prefix,port,vpn_address,clients)


def start_host(root, stamp, expected_origin=None):
    log=root/'logs'/('mobile-start-'+stamp)
    with log.with_suffix('.out.txt').open('wb') as out,log.with_suffix('.err.txt').open('wb') as err:
        process=subprocess.Popen(host_command('start','--home',str(root)),stdout=out,stderr=err,
                                 creationflags=getattr(subprocess,'CREATE_NO_WINDOW',0))
    deadline=time.monotonic()+20
    while time.monotonic()<deadline:
        if process.poll() is not None:
            break
        result=launcher.status(root)
        if result.get('ready') and result.get('launcher')==launcher.BUILD and result.get('pid')==process.pid:
            if expected_origin and result['url']!=expected_origin:
                stopped=launcher.stop(root)
                if not stopped['stopped']:
                    raise ValueError(stopped['message'])
                break
            return result
        time.sleep(.25)
    raise ValueError('主机未在预期地址就绪，请查看 logs/'+log.name+'.err.txt')


def apply_connection(root,address,prefix,port,vpn_address,clients):
    manifest=launcher.read_manifest(root)
    previous=launcher.lan_network.normalize(manifest.get('network',{}),manifest['port'])
    subnet=str(ipaddress.ip_network(f'{address}/{prefix}',strict=False))
    networks=list(dict.fromkeys([subnet,*([vpn_address+'/32',*clients] if vpn_address else [])]))
    mode='vpn' if vpn_address else 'lan'
    extras=[vpn_address] if vpn_address else []
    port=launcher.port_number(port)
    before=launcher.status(root)
    if before.get('running') and not before.get('ready'):
        raise ValueError('已有主机尚未就绪，请查看原启动日志')
    stamp=datetime.now().strftime('%Y%m%d-%H%M%S-%f')
    same_certificate=previous['mode']==mode and previous['address']==address and previous.get('additional_addresses',[])==extras and previous.get('ca')
    if same_certificate:
        try:launcher.lan_network.tls_context(previous)
        except (ValueError,OSError):same_certificate=False

    updated=dict(manifest)
    reuse=None
    if same_certificate:
        cert={key:previous[key] for key in ('cert','key','ca')}
    else:
        certificate_dir=root/'certificates'/('mobile-'+stamp)
        old_ca=Path(previous['ca']) if previous.get('ca') else None
        folders=[Path(manifest['mobile_ca_dir'])] if manifest.get('mobile_ca_dir') else []
        if old_ca:folders.append(old_ca.parent)
        for folder in folders:
            public=folder/'ca.crt'
            if (folder/'ca-private.pem').is_file() and public.is_file():
                if old_ca and public.read_bytes()!=old_ca.read_bytes():continue
                reuse=folder
                break
        if (old_ca or folders) and reuse is None:
            raise ValueError('找不到原CA的签发私钥。请恢复原证书目录后重试，以保留已配对设备的信任')
        from scripts.make_lan_certificate import generate
        cert=generate(address,certificate_dir,reuse,extras,bool(vpn_address))
        updated['mobile_ca_dir']=str(reuse or certificate_dir)
    desired=launcher.lan_network.normalize(dict(mode=mode,address=address,additional_addresses=extras,
                                               client_networks=networks,**{k:cert[k] for k in ('cert','key','ca')}),port)
    launcher.lan_network.tls_context(desired)
    updated.update(network=desired,port=port)
    primary=desired['origins'][0]
    result=dict(home=str(root),url=primary,origins=desired['origins'],subnets=networks,subnet=subnet,
                ca=cert['ca'],ca_reused=bool(same_certificate or reuse))
    if (before.get('ready') and before.get('launcher')==launcher.BUILD and desired==previous
            and set(desired['origins'])<=set(before.get('listening_origins',[]))):
        return {**result,'service':before}

    if before.get('running'):
        stopped=launcher.stop(root)
        if not stopped['stopped']:
            raise ValueError(stopped['message'])
    with launcher.instance_lock(root):
        if launcher.read_manifest(root)!=manifest:
            raise ValueError('运行配置已被其他程序修改，请刷新后重试')
        shutil.copy2(root/'runtime.json',root/('runtime.before-mobile-'+stamp+'.json'))
        launcher.atomic_json(root/'runtime.json',updated)
    try:
        service=start_host(root,stamp,primary)
    except (ValueError,OSError) as failure:
        try:
            with launcher.instance_lock(root):
                current=launcher.read_manifest(root)
                if current!=updated:
                    raise ValueError('运行配置已变化')
                launcher.atomic_json(root/'runtime.json',manifest)
        except (ValueError,OSError) as rollback_error:
            raise ValueError(f'{failure}；暂无法安全恢复原配置：{rollback_error}') from failure
        if before.get('running'):
            try:start_host(root,stamp+'-rollback',before['url'])
            except (ValueError,OSError) as restart_error:
                raise ValueError(f'{failure}；原配置已恢复，但重新启动失败：{restart_error}') from failure
            raise ValueError(f'{failure}；已恢复原配置并重新启动') from failure
        raise ValueError(f'{failure}；已恢复原配置，主机仍为停止状态') from failure
    return {**result,'service':service}


def run(home=None):
    import tkinter as tk
    from tkinter import ttk,filedialog,messagebox
    import qrcode
    from PIL import ImageTk
    window=tk.Tk();window.title('Winner · 开启手机连接');window.geometry('980x780')
    events=queue.Queue();store=None;current=None;qr_photo=None;qr_bitmap=None;invitation_text='';pending=[];devices=[];busy=False;firewall_report=None
    default=Path(os.environ.get('LOCALAPPDATA',''))/'WinnerAssistant-Pilot-20261024'
    data=tk.StringVar(value=str(home or (default if (default/'runtime.json').is_file() else launcher.default_home())))
    status=tk.StringVar(value='选择已有数据目录和手机可互访的网卡。只调整连接，不新建账号或数据库。')
    frame=ttk.Frame(window,padding=16);frame.pack(fill='both',expand=True)
    ttk.Label(frame,text='Winner · 开启手机连接',font=('Microsoft YaHei',20)).pack(anchor='w')
    row=ttk.Frame(frame);row.pack(fill='x',pady=8);ttk.Entry(row,textvariable=data).pack(side='left',fill='x',expand=True)
    ttk.Button(row,text='选择已有数据目录',command=lambda:data.set(filedialog.askdirectory() or data.get())).pack(side='left')
    mapping={}
    choice=tk.StringVar()
    combo=ttk.Combobox(frame,textvariable=choice,state='readonly');combo.pack(fill='x')
    ttk.Label(frame,text='端口沿用原配置。更换网络时先刷新，核对实际Wi-Fi或网线地址。').pack(anchor='w',pady=5)
    vpn_choice=tk.StringVar();vpn_clients=tk.StringVar()
    ttk.Label(frame,text='可选：VPN双通道（先在电脑和手机接入组网客户端）').pack(anchor='w')
    vpn_combo=ttk.Combobox(frame,textvariable=vpn_choice,state='readonly');vpn_combo.pack(fill='x')
    network_status=tk.StringVar()
    ttk.Label(frame,textvariable=network_status,wraplength=930).pack(anchor='w',pady=4)
    ttk.Label(frame,text='已授权手机/电脑的VPN IPv4地址，逗号分隔；不填写整个VPN网段').pack(anchor='w')
    ttk.Entry(frame,textvariable=vpn_clients).pack(fill='x')
    toolbar=ttk.Frame(frame);toolbar.pack(fill='x')
    body=ttk.Frame(frame);body.pack(fill='both',expand=True,pady=8);left=ttk.Frame(body);left.pack(side='left',fill='both',expand=True);right=ttk.Frame(body);right.pack(side='right',fill='both',expand=True,padx=16)
    qr=ttk.Label(left,text='开启后显示5分钟、单设备一次性配对二维码');qr.pack()
    url=tk.StringVar();ttk.Entry(left,textvariable=url,state='readonly').pack(fill='x',pady=8)
    identity_text=tk.StringVar();ttk.Label(left,textvariable=identity_text,wraplength=430).pack(anchor='w',pady=5)
    ttk.Label(left,text='手机：连接电脑同一网络 → Winner“扫码配对”\n核对电脑身份 → 电脑同意设备 → 按引导信任CA\n以后点“已配对电脑”连接；业务仍使用本人账号。',wraplength=430).pack(anchor='w')
    ttk.Label(right,text='等待确认（核对手机与电脑的6位确认码）').pack(anchor='w');requests=tk.Listbox(right,height=5);requests.pack(fill='x')
    ttk.Label(right,text='已配对设备（移除不等于退出平台账号）').pack(anchor='w',pady=(12,0));known=tk.Listbox(right,height=5);known.pack(fill='x')
    ttk.Label(frame,textvariable=status,wraplength=930).pack(fill='x',pady=10)
    def work(action):
        nonlocal busy
        if busy:return
        busy=True;status.set('正在检查并启动，请稍候…')
        def target():
            try:events.put(('ready',action()))
            except Exception as e:events.put(('error',str(e)))
        threading.Thread(target=target,daemon=True).start()
    def refresh_network():
        if busy:return
        try:
            manifest=launcher.read_manifest(launcher.home_path(data.get()))
            network=manifest.get('network',{})
            configured=network.get('address')
            extras=network.get('additional_addresses',[])
        except (ValueError,OSError):
            network={};configured=None;extras=[]
        rows=launcher.lan_network.candidate_addresses(True)
        mapping.clear()
        overlay=launcher.lan_network.OVERLAY
        vpn_addresses=[]
        for row in rows:
            if ipaddress.ip_address(row['address']) in overlay:
                vpn_addresses.append(row['address'])
            elif isinstance(row.get('prefix'),int):
                mapping[f"{row['interface']} · {row['address']}/{row['prefix']}"]=row
        combo.configure(values=list(mapping))
        preferred=[key for key,row in mapping.items()
                   if row['interface'].lower() in ('wlan','wi-fi','wifi','以太网','ethernet')]
        choice.set(next((key for key,row in mapping.items() if row['address']==configured),
                        preferred[0] if len(preferred)==1 else next(iter(mapping)) if len(mapping)==1 else ''))
        vpn_combo.configure(values=['',*vpn_addresses])
        vpn_choice.set(extras[0] if extras and extras[0] in vpn_addresses else '')
        vpn_clients.set(', '.join(str(net.network_address) for net in
                        map(ipaddress.ip_network,network.get('client_networks',[]))
                        if net.prefixlen==32 and net.subnet_of(overlay) and str(net.network_address) not in extras))
        missing=[address for address in [configured,*extras] if address and address!='127.0.0.1'
                 and address not in {row['address'] for row in rows}]
        network_status.set('原配置地址当前不可用：'+', '.join(missing) if missing else '请核对实际网卡，VPN地址须来自已连接的组网客户端。')

    def enable():
        if choice.get() not in mapping:
            messagebox.showinfo('选择网卡','请刷新并选择实际WLAN或以太网。',parent=window)
            return
        try:
            row=mapping[choice.get()]
            root=launcher.home_path(data.get())
            manifest=launcher.read_manifest(root)
            vpn=vpn_choice.get() or None
            clients=[value.strip() for value in vpn_clients.get().split(',') if value.strip()]
            if manifest.get('network',{}).get('mode')=='vpn' and not vpn:
                if not messagebox.askyesno('仅开启局域网','继续将关闭原VPN入口。需要保留异地访问时，请连接组网客户端并刷新网卡。',parent=window):return
        except (OSError,ValueError) as exc:
            status.set(str(exc))
            return
        work(lambda:prepare(root,row['address'],row['prefix'],manifest['port'],vpn,clients))
    def refresh_qr():
        nonlocal qr_photo,qr_bitmap,invitation_text
        if not store:return
        invitation=store.invitation();invitation_text=invitation;image=qr_image(invitation);qr_bitmap=image
        qr_photo=ImageTk.PhotoImage(image);qr.configure(image=qr_photo,text='');who=store.identity();identity_text.set('主机：'+who['name']+'\n编号：'+who['home_id']+'\nCA SHA-256：'+who['ca_sha256']);status.set('二维码5分钟有效，只能申请一台设备。请不要把截图发到群里。')
    def decide(approve):
        selected=requests.curselection()
        if not store or not selected:return
        row=pending[selected[0]]
        if approve and not messagebox.askyesno('核对手机确认码',f"设备：{row['name']}\n确认码：{row['code']}\n与手机一致才允许。此操作不授予平台账号权限。",parent=window) :return
        try:store.decide(row['id'],approve)
        except Exception as e:status.set(str(e))
    def revoke():
        selected=known.curselection()
        if store and selected and messagebox.askyesno('移除设备','撤销此设备的便捷连接？平台账号登录仍需单独退出。',parent=window):store.revoke(devices[selected[0]]['id'])
    def firewall():
        nonlocal firewall_report
        if not current:return
        if not getattr(sys,'frozen',False):status.set('源码模式请按指南限定实际运行程序；便携EXE版提供Windows授权放行。');return
        address=launcher.lan_network.urlsplit(current['url']).hostname;port=launcher.read_manifest(Path(current['home']))['port']
        # Values are validated local addresses, integers and escaped literal paths; no remote input.
        executable=sys.executable.replace("'","''")
        receipt=Path(current['home'])/'logs'/('firewall-'+__import__('secrets').token_hex(8)+'.json');report_path=str(receipt).replace("'","''");firewall_report=(receipt,time.monotonic())
        addresses=[__import__('urllib.parse',fromlist=['urlsplit']).urlsplit(origin).hostname for origin in current.get('origins',[current['url']])]
        local=','.join("'"+launcher.lan_network.connection_address(a,True)+"'" for a in addresses)
        remote=','.join("'"+str(ipaddress.ip_network(n,strict=True))+"'" for n in current.get('subnets',[current['subnet']]))
        rule=f"try {{ New-NetFirewallRule -DisplayName 'Winner Mobile {address} {port}' -Direction Inbound -Action Allow -Protocol TCP -LocalAddress {local} -LocalPort {port} -RemoteAddress {remote} -Program '{executable}' -Profile Any -ErrorAction Stop | Out-Null; @{{ok=$true}} | ConvertTo-Json | Set-Content -LiteralPath '{report_path}' -Encoding UTF8 }} catch {{ @{{ok=$false;message=$_.Exception.Message}} | ConvertTo-Json | Set-Content -LiteralPath '{report_path}' -Encoding UTF8 }}"
        import base64
        encoded=base64.b64encode(rule.encode('utf-16le')).decode()
        from ctypes import windll
        rc=windll.shell32.ShellExecuteW(None,'runas','powershell.exe',f'-NoProfile -EncodedCommand {encoded}',None,0)
        status.set('已请求Windows管理员授权；授权窗口完成后，用手机验证实际互访。' if rc>32 else '未获得Windows管理员授权，尚未创建放行规则。')
    def copy_invitation():
        if invitation_text:window.clipboard_clear();window.clipboard_append(invitation_text);status.set('配对信息已复制，5分钟有效，请只在本人手机中粘贴。')
    def save_qr():
        if qr_bitmap is None:return
        name=filedialog.asksaveasfilename(defaultextension='.png',initialfile='Winner-pairing.png',filetypes=[('PNG图片','*.png')])
        if name:qr_bitmap.save(name);status.set('二维码已另存；邀请仍只有5分钟有效，勿公开分享。')
    ttk.Button(toolbar,text='开启手机连接',command=enable).pack(side='left');ttk.Button(toolbar,text='刷新网卡',command=refresh_network).pack(side='left',padx=6);ttk.Button(toolbar,text='刷新二维码',command=refresh_qr).pack(side='left',padx=6)
    ttk.Button(toolbar,text='授权放行防火墙',command=firewall).pack(side='left');ttk.Button(right,text='核对后允许',command=lambda:decide(True)).pack(fill='x');ttk.Button(right,text='拒绝',command=lambda:decide(False)).pack(fill='x');ttk.Button(right,text='移除选中设备',command=revoke).pack(fill='x')
    ttk.Button(toolbar,text='复制配对信息',command=copy_invitation).pack(side='left',padx=6);ttk.Button(toolbar,text='另存二维码',command=save_qr).pack(side='left')
    def poll():
        nonlocal busy,store,current,pending,devices,firewall_report
        if firewall_report:
            receipt,started=firewall_report
            if receipt.is_file():
                try:
                    result=json.loads(receipt.read_text(encoding='utf-8-sig'));status.set('限定防火墙规则已创建，请用手机验证实际互访。' if result.get('ok') else '防火墙未放行：'+result.get('message','未知错误'));firewall_report=None
                except (ValueError,OSError):pass
            elif time.monotonic()-started>120:status.set('尚未确认防火墙放行，可能管理员授权已取消；请重试或手动核对。');firewall_report=None
        try:
            while True:
                kind,result=events.get_nowait();busy=False
                if kind=='error':status.set('未完成：'+result)
                else:
                    current=result;data.set(result['home']);store=PairingStore(Path(result['home']));url.set(result['url']);refresh_qr()
                    service=result['service']
                    missing=service.get('unavailable_addresses',[])
                    network_status.set('主机 '+service['launcher']+' 已就绪 · '+ '、'.join(service['listening_origins'])
                                       + ('；未监听：'+ '、'.join(missing) if missing else ''))
                    status.set(('已沿用原CA。' if result['ca_reused'] else '首次连接需在手机安装此电脑CA。')
                               +'新设备请扫码；已配对设备可直接连接。无法互访时核对防火墙和网络。')
        except queue.Empty:pass
        if store:
            selected=requests.curselection();selected_id=pending[selected[0]]['id'] if selected and selected[0]<len(pending) else None
            pending=store.pending();requests.delete(0,'end')
            for i,r in enumerate(pending):
                requests.insert('end',r['name']+' · '+r['code'])
                if r['id']==selected_id:requests.selection_set(i)
            next_devices=store.devices()
            if next_devices!=devices:
                devices=next_devices;known.delete(0,'end')
                for r in devices:known.insert('end',r['name']+(' · 已移除' if r['revoked'] else ' · 已配对'))
        window.after(1000,poll)
    refresh_network();poll();window.mainloop()

def main(args=None):
    p=argparse.ArgumentParser();p.add_argument('--home');a=p.parse_args(args);run(a.home)
