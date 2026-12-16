# 移动端与网络

| 路径 | 能力 | 本次公开候选的验证边界 |
|---|---|---|
| Python Web | 本机项目管理与治理 | Windows 上的示例登录、列表和自动化回归 |
| 局域网主机工具 | 证书、地址检查、配对、备份、同步 | 保留源码，未随本机入口启用；非公网部署指南 |
| [Android 0.19.0](mobile-019.md) 试用源码 | 本机工作台、固定群、临时室、文档知识库、协作看板、甘特图、运营驾驶舱 | Windows 编译和策略测试。没有分发签名或设备兼容承诺 |
| iOS 0.17.0 预览 | 固定群只读任务、本页排期、可选钥匙串凭证、固定群文字消息、临时协作室、资料与本场收藏 | SwiftUI 源码，尚未用 Xcode 编译。没有整库或后台通知 |

## Android 开发构建

在 Windows 上准备 JDK 17、Python 3.12 虚拟环境及运行依赖、Android SDK Platform 35、含 aapt2、D8、zipalign 和 apksigner 的 Build Tools 35。建议 SDK 使用单一构建工具版本。使用同盘的源码、SDK 和输出路径，减少 Windows 路径问题。将 ANDROID_HOME 指向 SDK。输出路径需尚不存在，签名目录须为源码以外的私人目录。

```powershell
$work = Join-Path (Split-Path $PWD.Path -Parent) "commons-local-build"
$env:WINNER_MAVEN_CACHE = Join-Path $work "maven"
python -m pip install -r requirements-android.txt
python winner_android/scripts/fetch_pairing_dependency.py
python winner_android/scripts/build_apk.py --sdk "$env:ANDROID_HOME" --signing-dir "$work/signing" --out "$work/build-01"
```

构建脚本校验 ZXing Core 3.5.3，下载 Chaquopy 16.1.0 和 CPython 3.11.10-1 运行组件，运行 Java 策略测试并验证签名。首轮会生成独立的开发签名材料。不要提交或分享 signing 文件夹。发布前另行检查所有原生库和许可。更换密钥不能覆盖原签名应用；采用隔离模拟器或测试设备，不要为试装卸载有数据的版本。

原项目摄影素材已移除，部分界面使用无图布局。测试时先用虚构数据创建管理库，新增任务，再邀请另一台测试设备，检查入群前历史隔离、任务反馈、撤销授权、离线重连及关闭提醒。测试前后不要保存带二维码、邀请码或账号信息的截图。

## 协作边界

- 双方需网络互通。作为主机的电脑或手机须在线；同名 Wi-Fi 可能隔离终端。历史 VPN 适配依赖另行建立的可信网络。
- 本机入口只接收回环请求。研究局域网能力可从 [主机命令入口](../winner_agent_mvp/host_cli.py)、[网络策略](../winner_agent_mvp/lan_network.py)、[移动配对](../winner_agent_mvp/mobile_pairing.py) 开始。图形配对工具另依赖 Tk、Pillow 与 qrcode。未作为默认部署测试。
- 配对关注设备和主机身份，登录关注业务权限。不要关闭证书验证。换网先核对实际地址，再处理证书与主机发现。
- iOS 请在支持 Swift Playgrounds 的 Apple 环境打开 [WinnerRoom.swiftpm](../winner_ios/WinnerRoom.swiftpm)，配置自己的签名团队与包标识。仅使用虚构数据做跨平台试验。
