import SwiftUI
import Network
import CryptoKit
import AVFoundation

@main struct WinnerRoomApp: App {
    var body: some Scene { WindowGroup { RoomScreen() } }
}

struct Packet: Codable {
    let op: String
    var body: String? = nil
    var from: String? = nil
    var role: String? = nil
    var rows: [String]? = nil
    var file: String? = nil
}

@MainActor final class Room: ObservableObject {
    @Published var status = "请扫描社长手机展示的邀请二维码"
    @Published var lines: [String] = []
    @Published var rows: [String] = []
    @Published var messagesReceived = 0
    @Published var joined = false
    @Published var connecting = false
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
        guard parts.count == 5, Array(parts.prefix(3)) == ["winnerroom:", "", "join"],
              parts[4].range(of:"^[a-f0-9]{64}$",options:.regularExpression) != nil,
              let ip = IPv4Address(parts[3]) else { status = "邀请码无效"; return }
        let b = [UInt8](ip.rawValue)
        guard b[0] == 10 || (b[0] == 192 && b[1] == 168) ||
                (b[0] == 172 && (16...31).contains(b[1])) else {status = "仅限局域网"; return}
        connecting = true; status = "正在连接…"
        let c = NWConnection(host:.ipv4(ip),port:18464,using:.tcp)
        connection = c
        c.stateUpdateHandler = { [weak self,weak c] state in
            Task { @MainActor in
                guard let self, let c, self.connection === c else {return}
                if case .failed = state {self.leave("连接失败，请重新扫码")}
            }
        }
        c.start(queue:.main)
        let local = Data((0..<32).map {_ in UInt8.random(in:0...255)})
        c.send(content:local,completion:.idempotent)
        read(c,32) { [weak self] remote in
            guard let self else {return}
            func derive(_ tag: UInt8) -> Data {
                Data(HMAC<SHA256>.authenticationCode(for:Data([tag])+local+remote,
                    using:SymmetricKey(data:Data(parts[4].utf8))))
            }
            self.tx = SymmetricKey(data:derive(0)); self.rx = SymmetricKey(data:derive(1))
            self.status = "请当面核对 " + derive(2).prefix(3).map {String(format:"%02x",$0)}.joined()
            self.send(Packet(op:"join"))
            self.receive(c)
        }
        DispatchQueue.main.asyncAfter(deadline:.now()+85) { [weak self] in
            if let self, self.connection === c && !self.joined {self.leave("等待结束，请重新扫码")}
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
        guard let tx, let c=connection else {return}
        do {
            let box=try AES.GCM.seal(JSONEncoder().encode(packet),using:tx,nonce:nonce(sent))
            sent += 1
            let body=box.ciphertext+box.tag
            c.send(content:be(UInt32(body.count))+body,completion:.idempotent)
        } catch {leave("发送失败")}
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
                    let packet=try JSONDecoder().decode(Packet.self,from:AES.GCM.open(box,using:rx))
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
    @State private var tab = 0
    @State private var seen = 0
    @State private var stars: Set<Int> = []
    @State private var onlyStars = false
    @Environment(\.scenePhase) var phase

    private var workspace: some View {
        NavigationStack {
            List {
                Section("临时协作室") {
                    Label(room.status, systemImage: "antenna.radiowaves.left.and.right")
                        .foregroundColor(.teal)
                    if room.joined {
                        Button("查看消息"){ tab = 1 }
                        Button("浏览资料"){ tab = 2 }
                    } else if !room.connecting {
                        Button("扫码加入"){ scan = true }
                        SecureField("或输入临时邀请码", text: $code)
                            .textInputAutocapitalization(.never)
                            .autocorrectionDisabled()
                        Button("连接"){ room.join(code); code = "" }.disabled(code.isEmpty)
                    }
                    if room.joined || room.connecting {
                        Button("离开", role: .destructive){ room.leave() }
                    }
                }
                Section("使用提示") {
                    Text("与房主连接同一 Wi-Fi，核对六位连接码。仅支持临时房间，离开或进入后台后清空本场资料。")
                }
            }.navigationTitle("Winner 助手")
        }
    }

    private var messages: some View {
        NavigationStack {
            VStack {
                if !room.joined { Text("请先从工作台加入临时协作室") }
                List(Array(room.lines.enumerated()), id: \.offset) { item in Text(item.element) }
                if room.joined {
                    HStack {
                        TextField("输入消息", text: $draft).textFieldStyle(.roundedBorder)
                        Button("发送"){
                            room.send(Packet(op: "message", body: draft)); draft = ""
                        }.disabled(draft.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || draft.utf16.count > 1500)
                    }.padding()
                }
            }.navigationTitle("消息")
        }
    }

    private var resources: some View {
        NavigationStack {
            List {
                Toggle("仅看本场收藏", isOn: $onlyStars)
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
        stars.removeAll(); onlyStars = false; seen = 0; filter = ""; draft = ""; code = ""; tab = 0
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
                    Text("Winner 0.11.0 · iOS 成员端预览")
                    Text("最近 32 条消息和资料收藏仅本场有效。")
                    if room.joined { Button("退出协作室", role: .destructive){ room.leave() } }
                }.navigationTitle("我的")
            }.tabItem { Label("我的", systemImage: "person") }.tag(3)
        }.tint(.teal)
        .sheet(isPresented: $scan){ Scanner { text in scan = false; room.join(text) } }
        .onChange(of: tab){ if $0 == 1 { seen = room.messagesReceived } }
        .onChange(of: room.messagesReceived){ if tab == 1 { seen = $0 } }
        .onChange(of: room.joined){ if !$0 { resetSession() } }
        .onChange(of: phase){ if $0 == .background { scan = false; room.leave(); resetSession() } }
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
              text.hasPrefix("winnerroom://join/") else {return}
        done?(text);done=nil
    }
}
