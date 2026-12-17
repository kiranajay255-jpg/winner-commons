"""Windows sync center. All disk/network work is off the Tk event thread."""
import os
from pathlib import Path
import queue
import threading
import tkinter as tk
from tkinter import ttk, filedialog, messagebox, simpledialog

import lan_network
import local_launcher
import peer_discovery
import phone_transfer
import trusted_devices
import wire_sync


class Center:
    def __init__(self, win):
        self.win = win
        win.title("Winner 助手   /   设备控制中心   0.23.0")
        win.geometry("820x660")
        win.minsize(760, 620)
        win.configure(bg="#eef3f5")
        style = ttk.Style()
        style.theme_use("clam")
        style.configure(".", font=("Microsoft YaHei UI", 10), background="#eef3f5", foreground="#173048")
        style.configure("TButton", padding=(12, 8), borderwidth=0, background="#dce8ed")
        style.map("TButton", background=[("active", "#c9dce5")])
        style.configure("Go.TButton", background="#006958", foreground="white")
        style.map("Go.TButton", background=[("active", "#005143")])
        style.configure("TEntry", padding=6)
        style.configure("TCombobox", padding=5)
        style.configure("Treeview", rowheight=30)
        self.events = queue.Queue()
        self.busy = False
        self.stop = threading.Event()
        self.widgets = []
        self.home = tk.StringVar(value=str(Path(os.environ.get("LOCALAPPDATA", "."))/"WinnerAssistant-Pilot-20261024"))
        self.password = tk.StringVar()
        self.address = tk.StringVar()
        self.remote = tk.StringVar()
        self.mode = tk.StringVar(value="社团同步")
        self.status = tk.StringVar(value="先停止电脑主机并备份。首次连接请在双方打开配对，配对后再同步。")
        self.code = tk.StringVar()
        self.incoming = tk.StringVar()
        self.identity = tk.StringVar(value="本机编号待解锁")
        self.modes = ["社团同步", "首次配对"]
        head = tk.Frame(win, bg="#14364b", padx=24, pady=16)
        head.pack(fill="x")
        tk.Label(head,text="Winner   /   设备控制中心",bg="#14364b",fg="white",
                 font=("Microsoft YaHei UI",17,"bold")).pack(side="left")
        tk.Label(head,textvariable=self.identity,bg="#14364b",fg="#a5e4ce").pack(side="right")
        body = ttk.Frame(win, padding=(22,12))
        body.pack(fill="both",expand=True)
        def row():
            box = ttk.Frame(body)
            box.pack(fill="x", pady=4)
            return box
        def label(box, text):
            ttk.Label(box,text=text,width=11).pack(side="left")
        def field(box, var, **kw):
            entry=ttk.Entry(box,textvariable=var,**kw)
            entry.pack(side="left",fill="x",expand=True,padx=5)
            self.widgets.append(entry)
        def button(box,text,command,primary=False):
            b=ttk.Button(box,text=text,command=command,style="Go.TButton" if primary else "TButton")
            b.pack(side="left",padx=4)
            self.widgets.append(b)
            return b
        box=row()
        label(box,"数据目录")
        field(box,self.home)
        button(box,"浏览",self.browse)
        box=row()
        label(box,"交换口令")
        field(box,self.password,show="●")
        button(box,"读取设备",lambda:self.manage("list"),True)
        button(box,"导出加密包",self.export)
        box=row()
        label(box,"操作模式")
        for mode in self.modes:
            option=ttk.Radiobutton(box,text=mode,value=mode,variable=self.mode)
            option.pack(side="left",padx=10)
            self.widgets.append(option)
        box=row()
        label(box,"本机地址")
        self.local=ttk.Combobox(box,textvariable=self.address,width=18)
        self.local.pack(side="left",padx=4,expand=True,fill="x")
        self.widgets.append(self.local)
        button(box,"刷新网卡",self.refresh)
        button(box,"开启接收",lambda:self.run(True),True)
        self.cancel=button(box,"停止等待",self.stop.set)
        self.cancel.state(["disabled"])
        box=row()
        label(box,"对端地址")
        self.targets=ttk.Combobox(box,textvariable=self.remote)
        self.targets.pack(side="left",expand=True,fill="x",padx=4)
        self.widgets.append(self.targets)
        button(box,"发现设备",self.find)
        button(box,"发起连接",lambda:self.run(False),True)
        box=row()
        label(box,"对端配对码")
        field(box,self.incoming,width=15)
        ttk.Label(box,textvariable=self.code,foreground="#006958",width=34).pack(side="left",padx=12)
        ttk.Label(body,textvariable=self.status,wraplength=706,background="#d6ece8",padding=10).pack(fill="x",pady=5)
        box=row()
        label(box,"可信设备")
        button(box,"重命名",lambda:self.manage("rename"))
        button(box,"撤销信任",lambda:self.manage("revoke"))
        self.tree=ttk.Treeview(body,columns=("name","id","date"),show="headings",height=4,selectmode="browse")
        for k, t in zip(self.tree["columns"],("本地备注","设备编号末八位","配对日期")):
            self.tree.heading(k,text=t)
        self.tree.pack(fill="both",expand=True)
        for var in (self.home,self.password):
            var.trace_add("write",self.clear)
        self.mode.trace_add("write",lambda *_:self.incoming.set(""))
        win.protocol("WM_DELETE_WINDOW",self.close)
        win.after(75,self.poll)
        win.after(150,self.refresh)

    def clear(self,*args):
        self.tree.delete(*self.tree.get_children())
        self.identity.set("本机编号待解锁")
        self.remote.set("")
        self.targets["values"]=()

    def browse(self):
        folder=filedialog.askdirectory()
        if folder:
            self.home.set(folder)

    def close(self):
        if self.busy:
            self.stop.set()
            self.status.set("正在等待操作安全结束，请稍后关闭。")
        else:
            self.win.destroy()

    def poll(self):
        while not self.events.empty():
            self.events.get_nowait()()
        self.win.after(75,self.poll)

    def complete(self, message):
        self.busy=False
        self.code.set("")
        for w in self.widgets:
            w.state(["!disabled"])
        self.cancel.state(["disabled"])
        self.status.set(message)

    def submit(self, work, done, receive=False, auth=True):
        if self.busy:
            return
        root=Path(self.home.get()).resolve()
        pw=self.password.get()
        if auth and not (12<=len(pw)<=64 and pw.isascii() and pw.isalnum() and not pw.isalpha() and not pw.isdigit()):
            self.status.set("请填写 12 至 64 位英文与数字组合的交换口令。")
            return
        self.busy=True
        self.stop.clear()
        self.status.set("正在处理，请稍候…")
        for w in self.widgets:
            w.state(["disabled"])
        if receive:
            self.cancel.state(["!disabled"])
        def execute():
            try:
                answer=work(root,pw)
                self.events.put(lambda:self.complete(done(answer)))
            except Exception as exc:
                msg=str(exc) if isinstance(exc,(ValueError,local_launcher.LaunchError,TimeoutError)) else ""
                self.events.put(lambda:self.complete(msg or "未完成，请检查目录、接收窗口、版本、口令及配对状态。"))
        threading.Thread(target=execute).start()

    def refresh(self):
        def done(rows):
            values=[r["address"] for r in rows]
            self.local["values"]=values
            if len(values)==1:
                self.address.set(values[0])
            return "核对本机 Wi-Fi 地址。首次使用请选择首次配对。"
        self.submit(lambda *_:lan_network.candidate_addresses(),done,auth=False)

    def manage(self,action):
        peer=self.tree.focus()
        name=""
        if action!="list" and not peer:
            self.status.set("请先在可信设备列表中选择一行。")
            return
        if action=="rename":
            name=simpledialog.askstring("设备备注","输入本地显示名称，最多 30 字")
            if not name:
                return
        if action=="revoke" and not messagebox.askyesno("撤销信任","撤销 "+peer[-8:]+" 后须重新配对，已同步的数据仍会保留。"):
            return
        def work(root,pw):
            with local_launcher.instance_lock(root):
                host=local_launcher.preflight(root)[0]["home_id"]
                return trusted_devices.Devices(root,host,wire_sync.secret(pw,host)).manage(action,peer,name)
        def done(data):
            self.tree.delete(*self.tree.get_children())
            self.identity.set("本机   "+data["id"][-8:] if data["peers"] else "尚无配对设备")
            for p in data["peers"]:
                self.tree.insert("","end",iid=p["id"],values=(p["name"],p["id"][-8:],p["date"]))
            return "本机信任 "+str(len(data["peers"]))+" 台设备。备注仅保存在本机。"
        self.submit(work,done)

    def find(self):
        mode=self.mode.get()
        def work(root,pw):
            key=wire_sync.secret(pw,local_launcher.preflight(root)[0]["home_id"])
            return peer_discovery.find(key)
        def done(peers):
            self.targets["values"]=peers
            self.remote.set(peers[0] if len(peers)==1 else "")
            return "发现 "+str(len(peers))+" 个地址，核对后发起连接。未发现时可手动输入。"
        self.submit(work,done)

    def export(self):
        target=filedialog.asksaveasfilename(defaultextension=".winnerphone",filetypes=[("加密整库","*.winnerphone")])
        if target and not Path(target).exists():
            self.submit(lambda r,p:phone_transfer.exchange(r,"export",Path(target),p),str)

    def run(self,receive):
        mode=self.mode.get()
        address=(self.address if receive else self.remote).get().strip()
        try:
            wire_sync.lan(address)
        except ValueError:
            self.status.set("请先选择正确的局域网 IPv4 地址。")
            return
        code=""
        if mode=="首次配对":
            code=trusted_devices.new_code() if receive else self.incoming.get().strip()
            if not code.isascii() or len(code)!=12 or not code.isdigit():
                self.status.set("请填写接收端显示的 12 位配对码。")
                return
        self.incoming.set("")
        def ready():
            self.status.set("接收窗口已打开，等待一台同库设备，90 秒后关闭。")
            self.code.set("本机配对码  "+code if code else "等待同步")
        def work(root,pw):
            return wire_sync.desktop(root,address,pw,receive=receive,code=code,
                                     ready=lambda:self.events.put(ready),cancelled=self.stop)
        def done(report):
            if "paired" in report:
                return "配对成功 · "+report["paired"][-8:]+"。点读取设备更新列表，切换模式后再同步。"
            return "发送 {sent} · 接收 {received} · 冲突 {conflicts}  ".format(**report)+"  ".join(report.get("groups",[]))
        self.submit(work,done,receive)


if __name__ == "__main__":
    win=tk.Tk()
    Center(win)
    win.mainloop()
