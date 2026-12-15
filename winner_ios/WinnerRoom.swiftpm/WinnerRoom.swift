import SwiftUI
import Network
import Security
import CryptoKit
import AVFoundation

@main struct WinnerRoomApp: App {
    var body: some Scene { WindowGroup { RoomScreen() } }
}

struct JobQuery: Codable {
    let action: String
    let page: Int
}
struct Assignment: Decodable {
    let key, title, state, due: String
    let progress: String?
    var blocked: Bool { state == "阻塞" || progress == "阻塞" }
    let pending: Bool
}
struct AssignmentPage: Decodable {
    let page, total: Int
    let jobs: [Assignment]
    var dated: [Assignment] {
        jobs.filter { !$0.due.isEmpty }.sorted {
            if $0.due == $1.due { return $0.key < $1.key }
            return $0.due < $1.due
        }
    }
}
struct Packet: Codable {
    let op: String
    var body: String? = nil
    var from: String? = nil
    var role: String? = nil
    var rows: [String]? = nil
    var file: String? = nil
    var job: JobQuery? = nil
}

@MainActor final class Room: ObservableObject {
    @Published var status = "请扫描社长手机展示的邀请二维码"
    @Published var lines: [String] = []
    @Published var rows: [String] = []
    @Published var messagesReceived = 0
    @Published var joined = false
    @Published var connecting = false
    private struct Member: Codable {
        let id, key, group, role: String
        let last: Int
    }
    private struct History: Decodable {
        struct Line: Decodable { let n: Int; let who, text: String }
        let log: [Line]
        let seq, pin: Int
    }
    @Published private(set) var fixed = false
    private struct Bookmark: Codable {
        let ip: String
        let member: Member
    }
    private var bookmarkQuery: [String:Any] {
        [kSecClass as String:kSecClassGenericPassword,
         kSecAttrService as String:"WinnerRoom.fixed.v1",
         kSecAttrAccount as String:"single-device"]
    }
    @Published private(set) var savedGroup = ""
    private func bookmark() -> Bookmark? {
        var query=bookmarkQuery
        query[kSecReturnData as String]=true
        var result:CFTypeRef?
        guard SecItemCopyMatching(query as CFDictionary,&result)==errSecSuccess,
              let data=result as? Data else { return nil }
        return try? JSONDecoder().decode(Bookmark.self,from:data)
    }
    func readLabel() {
        savedGroup=bookmark().map { String($0.member.group.prefix(6)) } ?? ""
    }
    func remember() {
        guard fixed,joined,!connecting,let address,let member else {return}
        guard let data=try? JSONEncoder().encode(Bookmark(ip:address.rawValue.map { String($0) }.joined(separator:"."),member:member)) else {return}
        var record=bookmarkQuery
        record[kSecValueData as String]=data
        record[kSecAttrAccessible as String]=kSecAttrAccessibleWhenUnlockedThisDeviceOnly
        let result=SecItemAdd(record as CFDictionary,nil)
        readLabel()
        status=result == errSecSuccess ? "已在本机钥匙串保存固定群 \(savedGroup)" : "保存失败，请检查是否已有固定群"
    }
    func forget() {
        let result=SecItemDelete(bookmarkQuery as CFDictionary)
        readLabel()
        status=result == errSecSuccess ? "已忘记，请社长移除原设备" : "未能删除，请稍后重试"
    }
    func resumeGroup() {
        guard !connecting,!joined,let entry=bookmark(),let ip=IPv4Address(entry.ip),
              privateNetwork(ip),validHex(entry.member.key,64),validHex(entry.member.id,32),
              validHex(entry.member.group,16) else {status="无法读取群凭证";return}
        leave()
        fixed=true; member=entry.member; address=ip; last=entry.member.last
        refresh()
    }
    private func privateNetwork(_ ip:IPv4Address) -> Bool {
        let b = [UInt8](ip.rawValue)
        return b[0] == 10 || (b[0] == 192 && b[1] == 168) ||
               (b[0] == 172 && (16...31).contains(b[1]))
    }
    private var member: Member?
    private var address: IPv4Address?
    @Published private(set) var assignments: AssignmentPage?
    private var requestedPage: Int?
    func tasks(_ page:Int) {
        guard fixed,joined,!connecting,(0...10000).contains(page) else {return}
        requestedPage=page
        send(Packet(op:"jobs",job:JobQuery(action:"list",page:page)))
    }
    private var last = 0
    private var connection: NWConnection?
    private var tx: SymmetricKey?
    private var rx: SymmetricKey?
    private var sent: UInt64 = 0, received: UInt64 = 0
    private var timer: Timer?
    private func be<T: FixedWidthInteger>(_ n: T) -> Data {
        var value = n.bigEndian
        return withUnsafeBytes(of: &value) { Data($0) }
    }
    private func nonce(_ counter: UInt64) throws -> AES.GCM.Nonce {
        try AES.GCM.Nonce(data: Data(repeating:0,count:4) + be(counter))
    }
    func leave(_ reason: String = "已退出") {
        member = nil; fixed = false; address = nil; last = 0
        assignments=nil; requestedPage=nil
        timer?.invalidate()
        connection?.cancel()
        connection = nil
        sent = 0; received = 0
        tx = nil; rx = nil
        rows = []; lines = []; messagesReceived = 0; joined = false; connecting = false
        status = reason
    }
    func join(_ raw: String) {
        leave()
        let parts = raw.components(separatedBy:"/")
        let circle = raw.hasPrefix("winnercircle://join/")
        guard (circle && parts.count == 6) || (raw.hasPrefix("winnerroom://join/") && parts.count == 5),
              let secret = parts.last, validHex(secret,64), !circle || validHex(parts[4],32),
              let ip = IPv4Address(parts[3]) else { status = "邀请码无效"; return }
        guard privateNetwork(ip) else {status = "仅限局域网"; return}
        fixed = circle; address = ip
        connect(ip,circle ? parts[4] : "",secret,Packet(op:"join"))
    }
    private func validHex(_ s:String,_ count:Int) -> Bool {
        s.utf8.count == count && s.utf8.allSatisfy { (48...57).contains($0) || (97...102).contains($0) }
    }
    func refresh() { send(Packet(op:"pull")) }
    private func connect(_ ip:IPv4Address,_ id:String,_ secret:String,_ packet:Packet) {
        connecting = true; status = "正在连接…"
        sent = 0; received = 0
        let c = NWConnection(host:.ipv4(ip),port:fixed ? 18465 : 18464,using:.tcp)
        connection = c
        c.stateUpdateHandler = { [weak self,weak c] state in
            Task { @MainActor in
                guard let self, let c, self.connection === c else {return}
                if case .failed = state {self.leave("连接失败，请重新扫码")}
            }
        }
        c.start(queue:.main)
        let local = Data((0..<32).map {_ in UInt8.random(in:0...255)})
        c.send(content:Data(id.utf8)+local,completion:.idempotent)
        read(c,32) { [weak self] remote in
            guard let self else {return}
            func derive(_ tag: UInt8) -> Data {
                Data(HMAC<SHA256>.authenticationCode(for:Data([tag])+local+remote,
                    using:SymmetricKey(data:Data(secret.utf8))))
            }
            self.tx = SymmetricKey(data:derive(0)); self.rx = SymmetricKey(data:derive(1))
            self.status = "请当面核对 " + derive(2).prefix(3).map {String(format:"%02x",$0)}.joined()
            self.write(packet)
            self.receive(c)
        }
        DispatchQueue.main.asyncAfter(deadline:.now() + (fixed ? 15 : 85)) { [weak self] in
            if let self, self.connection === c && self.connecting {self.leave("等待结束，请重新扫码")}
        }
    }
    private func read(_ c:NWConnection,_ size:Int,_ handle:@escaping (Data)->Void) {
        c.receive(minimumIncompleteLength:size,maximumLength:size) { [weak self] data,_,_,_ in
            Task { @MainActor in
                guard let self, self.connection === c else {return}
                guard let data, data.count == size else {self.leave("连接已结束");return}
                handle(data)
            }
        }
    }
    func send(_ packet:Packet) {
        if fixed {
            guard !connecting, let m=member, let ip=address else { return }
            if packet.op == "message" {
                guard let text=packet.body, text.utf16.count <= 180,
                      text.rangeOfCharacter(from:.controlCharacters) == nil,
                      !text.trimmingCharacters(in:.whitespacesAndNewlines).isEmpty else { return }
                connect(ip,m.id,m.key,Packet(op:"send",body:text))
            } else if packet.op == "pull" || packet.op == "jobs" { connect(ip,m.id,m.key,packet) }
        } else { write(packet) }
    }
    private func write(_ packet:Packet) {
        guard let tx, let c=connection else {return}
        do {
            let box=try AES.GCM.seal(JSONEncoder().encode(packet),using:tx,nonce:nonce(sent))
            sent += 1
            let body=box.ciphertext+box.tag
            c.send(content:be(UInt32(body.count))+body,completion:.idempotent)
        } catch {leave("发送失败")}
    }
    private func accept(_ bytes:Data) throws {
        connection?.cancel(); connection=nil; tx=nil; rx=nil; connecting=false
        if member == nil {
            let m=try JSONDecoder().decode(Member.self,from:bytes)
            guard validHex(m.id,32), validHex(m.key,64), validHex(m.group,16), m.last >= 0 else {
                throw URLError(.badServerResponse)
            }
            member=m; joined=true; last=m.last
            refresh()
            return
        }
        if let page=requestedPage {
            requestedPage=nil
            let reply=try JSONDecoder().decode(AssignmentPage.self,from:bytes)
            guard reply.page==page,reply.total>=0,reply.jobs.count==min(30,max(0,reply.total-30*page)),
                  Set(reply.jobs.map(\.key)).count==reply.jobs.count else {throw URLError(.badServerResponse)}
            assignments=reply
            status="已读取本设备任务 · 共 \(reply.total) 项"
            return
        }
        let h=try JSONDecoder().decode(History.self,from:bytes)
        guard let m=member, h.seq >= last, h.log.count <= 120,
              h.log.allSatisfy({ $0.n > m.last && $0.n <= h.seq }) else { throw URLError(.badServerResponse) }
        joined=true
        messagesReceived += h.log.filter { $0.n > last }.count
        last=h.seq
        lines=h.log.suffix(32).map { ($0.n == h.pin ? "置顶 · " : "") + $0.who + "\n" + $0.text }
        status="固定群 \(m.group.prefix(6)) · 设备 \(m.id.prefix(6)) · \(m.role)"
    }
    private func receive(_ c:NWConnection) {
        read(c,4) { [weak self] head in
            guard let self else {return}
            let count=head.reduce(0){$0*256+Int($1)}
            guard (16...1048576).contains(count) else {self.leave("数据异常");return}
            self.read(c,count) { [weak self] data in
                guard let self, let rx=self.rx else {return}
                do {
                    let box=try AES.GCM.SealedBox(nonce:self.nonce(self.received),
                        ciphertext:data.dropLast(16),tag:data.suffix(16))
                    let bytes=try AES.GCM.open(box,using:rx)
                    if self.fixed { try self.accept(bytes); return }
                    let packet=try JSONDecoder().decode(Packet.self,from:bytes)
                    self.received += 1
                    if packet.op == "welcome" && !self.joined {
                        self.joined = true; self.connecting = false
                        self.status = (packet.role ?? "成员")+" · 已加入"
                        self.rows = packet.rows ?? []
                        self.timer = Timer.scheduledTimer(withTimeInterval:25,repeats:true) { [weak self] _ in
                            Task { @MainActor in self?.send(Packet(op:"ping")) }
                        }
                    } else if self.joined && packet.op == "message" {
                        self.messagesReceived += 1
                        self.lines.append((packet.from ?? "成员")+"\n"+(packet.body ?? "")+(packet.file == nil ? "" : "（请在安卓端另存）"))
                        self.lines=Array(self.lines.suffix(32))
                    }
                    self.receive(c)
                } catch {self.leave("验证失败，请重新扫码")}
            }
        }
    }
}

struct RoomScreen: View {
    @StateObject private var room = Room()
    @State private var code = "", draft = "", filter = ""
    @State private var scan = false
    @State private var confirmGroup = false
    @State private var confirmForget = false
    @State private var taskMode = 0
    private func requestJoin(_ raw:String) {
        if raw.hasPrefix("winnercircle://join/") { code=raw; confirmGroup=true }
        else { room.join(raw); code="" }
    }
    @State private var tab = 0
    @State private var seen = 0
    @State private var stars: Set<Int> = []
    @State private var onlyStars = false
    @Environment(\.scenePhase) var phase

    private var workspace: some View {
        NavigationStack {
            List {
                Section("临时协作室与固定群") {
                    Label(room.status, systemImage: "antenna.radiowaves.left.and.right")
                        .foregroundColor(.teal)
                    if room.joined {
                        Button("查看消息"){ tab = 1 }
                        if !room.fixed { Button("浏览资料"){ tab = 2 } }
                    } else if !room.connecting {
                        Button("扫码加入"){ code=""; scan = true }
                        SecureField("或输入邀请码", text: $code)
                            .textInputAutocapitalization(.never)
                            .autocorrectionDisabled()
                        Button("连接"){ requestJoin(code) }.disabled(code.isEmpty)
                    }
                    if room.joined || room.connecting {
                        Button("离开", role: .destructive){ room.leave() }
                    }
                }
                if room.fixed && room.joined {
                    Section("分派给本设备 · 只读") {
                        Button("刷新群任务"){ room.tasks(0) }.disabled(room.connecting)
                        if let result=room.assignments {
                            Text("第 \(result.page+1) 页 · 共 \(result.total) 项")
                            DisclosureGroup("本页排期 · \(result.dated.count) 项") {
                                if result.dated.isEmpty { Text("本页暂无截止日期") }
                                ForEach(result.dated,id:\.key) { task in
                                    VStack(alignment:.leading) {
                                        Text(String(task.due.prefix(10))).font(.caption).foregroundColor(.teal)
                                        Text(task.title)
                                    }
                                }
                            }
                            Picker("本页筛选",selection:$taskMode) {
                                Text("全部").tag(0)
                                Text("阻塞 \(result.jobs.filter { $0.blocked }.count)").tag(1)
                                Text("待审核 \(result.jobs.filter { $0.pending }.count)").tag(2)
                            }.pickerStyle(.segmented)
                            let visible = result.jobs.filter { taskMode == 0 || (taskMode == 1 ? $0.blocked : $0.pending) }
                            if visible.isEmpty { Text("本页没有匹配的任务") }
                            ForEach(visible,id:\.key) { job in
                                VStack(alignment:.leading) {
                                    Text(job.title).font(.headline)
                                    Text((job.pending ? "待审核" : job.state)+" · "+(job.due.isEmpty ? "未排期" : job.due))
                                }
                            }
                            if result.page>0 { Button("上一页"){ room.tasks(result.page-1) }.disabled(room.connecting) }
                            if 30*(result.page+1)<result.total {
                                Button("下一页"){ room.tasks(result.page+1) }.disabled(room.connecting)
                            }
                        }
                    }
                }
                Section("固定群 · 本机钥匙串") {
                    if room.savedGroup.isEmpty {
                        if room.fixed && room.joined {
                            Button("记住这个固定群"){ room.remember() }.disabled(room.connecting)
                        }
                        Text("可选保存一个群的设备凭证和主机地址。仅限本机解锁后使用，不保存消息。")
                    } else {
                        if !room.joined && !room.connecting {
                            Button("重连固定群 \(room.savedGroup)"){ room.resumeGroup() }
                            Button("忘记此群",role:.destructive){ confirmForget=true }
                        } else { Text("已记住 \(room.savedGroup)") }
                    }
                }
                .alert("删除本机固定群凭证？",isPresented:$confirmForget){
                    Button("忘记",role:.destructive){ room.forget() }
                    Button("取消",role:.cancel){}
                }
                Section("使用提示") {
                    Text("与房主连接同一 Wi-Fi，核对六位连接码。固定群需手动刷新，离开或进入后台后清空本场资料。")
                }
            }.navigationTitle("Winner 助手")
        }
    }

    private var messages: some View {
        NavigationStack {
            VStack {
                if !room.joined { Text("请先从工作台加入协作室") }
                if room.fixed && room.joined {
                    Text(room.status)
                    Button("刷新群消息"){ room.refresh() }.disabled(room.connecting)
                }
                List(Array(room.lines.enumerated()), id: \.offset) { item in Text(item.element) }
                if room.joined {
                    HStack {
                        TextField("输入消息", text: $draft).textFieldStyle(.roundedBorder)
                        Button("发送"){
                            room.send(Packet(op: "message", body: draft)); draft = ""
                        }.disabled(draft.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || room.connecting || draft.utf16.count > (room.fixed ? 180 : 1500) || (room.fixed && draft.rangeOfCharacter(from:.controlCharacters) != nil))
                    }.padding()
                }
            }.navigationTitle("消息")
        }
    }

    private var resources: some View {
        NavigationStack {
            List {
                if room.fixed { Text("固定群任务请在工作台查看，暂不支持群资源下载") } else { Toggle("仅看本场收藏", isOn: $onlyStars) }
                if !room.joined { Text("加入后显示房主授权的资料") }
                ForEach(room.rows.indices, id: \.self) { i in
                    if (!onlyStars || stars.contains(i)) &&
                        (filter.isEmpty || room.rows[i].localizedCaseInsensitiveContains(filter)) {
                        HStack {
                            Text(room.rows[i])
                            Spacer()
                            Button {
                                if stars.contains(i) { stars.remove(i) } else { stars.insert(i) }
                            } label: {
                                Image(systemName: stars.contains(i) ? "star.fill" : "star")
                            }.buttonStyle(.borderless).accessibilityLabel(stars.contains(i) ? "取消收藏" : "收藏")
                        }
                    }
                }
            }.searchable(text: $filter, prompt: "搜索本场资料").navigationTitle("资源")
        }
    }

    private func resetSession(){
        taskMode = 0; stars.removeAll(); onlyStars = false; seen = 0; filter = ""; draft = ""; code = ""; tab = 0
    }
    var body: some View {
        TabView(selection: $tab) {
            workspace.tabItem { Label("工作台", systemImage: "square.grid.2x2") }.tag(0)
            messages.tabItem { Label("消息", systemImage: "message") }
                .badge(max(0,room.messagesReceived - seen)).tag(1)
            resources.tabItem { Label("资源", systemImage: "folder") }.tag(2)
            NavigationStack {
                List {
                    Text(room.status)
                    Text("Winner 0.17.0 · iOS 成员端预览")
                    Text("最近 32 条消息和资料收藏仅本场有效。")
                    if room.joined { Button("退出协作室", role: .destructive){ room.leave() } }
                }.navigationTitle("我的")
            }.tabItem { Label("我的", systemImage: "person") }.tag(3)
        }.tint(.teal).onAppear { room.readLabel() }
        .sheet(isPresented: $scan){ Scanner { text in scan = false; code = text } }
        .onChange(of: scan){ shown in if !shown && !code.isEmpty { requestJoin(code) } }
        .alert("确认加入固定群？",isPresented:$confirmGroup){
            Button("加入"){ room.join(code); code="" }
            Button("取消",role:.cancel){ code="" }
        } message: { Text("只接受当面核实的邀请。默认仅本场有效。可以在工作台主动记住一台主机。未保存或不再使用时请让社长移除设备。") }
        .onChange(of: tab){ if $0 == 1 { seen = room.messagesReceived } }
        .onChange(of: room.messagesReceived){ if tab == 1 { seen = $0 } }
        .onChange(of: room.joined){ if !$0 { resetSession() } }
        .onChange(of: phase){ if $0 == .background { scan = false; confirmGroup = false; room.leave(); resetSession() } }
    }
}

struct Scanner: UIViewControllerRepresentable {
    var done:(String)->Void
    func makeUIViewController(context:Context) -> Reader {let r=Reader();r.done=done;return r}
    func updateUIViewController(_ controller:Reader,context:Context){}
}
final class Reader:UIViewController,AVCaptureMetadataOutputObjectsDelegate {
    let session=AVCaptureSession()
    var done:((String)->Void)?
    var preview:AVCaptureVideoPreviewLayer?
    override func viewDidLoad(){
        super.viewDidLoad()
        AVCaptureDevice.requestAccess(for:.video){ granted in
            DispatchQueue.main.async { [weak self] in
                guard let self,granted,let camera=AVCaptureDevice.default(for:.video),
                      let input=try? AVCaptureDeviceInput(device:camera),self.session.canAddInput(input)
                else {self?.dismiss(animated:true);return}
                self.session.addInput(input)
                let output=AVCaptureMetadataOutput()
                guard self.session.canAddOutput(output) else {return}
                self.session.addOutput(output)
                output.setMetadataObjectsDelegate(self,queue:.main)
                output.metadataObjectTypes=[.qr]
                let layer=AVCaptureVideoPreviewLayer(session:self.session)
                layer.frame=self.view.bounds; self.view.layer.addSublayer(layer);self.preview=layer
                DispatchQueue.global().async { [session=self.session] in session.startRunning() }
            }
        }
    }
    override func viewDidLayoutSubviews(){super.viewDidLayoutSubviews();preview?.frame=view.bounds}
    override func viewDidDisappear(_ animated:Bool){super.viewDidDisappear(animated);session.stopRunning()}
    func metadataOutput(_ output:AVCaptureMetadataOutput,didOutput objects:[AVMetadataObject],from connection:AVCaptureConnection){
        guard let text=(objects.first as? AVMetadataMachineReadableCodeObject)?.stringValue,
              text.hasPrefix("winnerroom://join/") || text.hasPrefix("winnercircle://join/") else {return}
        done?(text);done=nil
    }
}
