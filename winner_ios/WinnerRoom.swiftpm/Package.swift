// swift-tools-version: 5.9
import PackageDescription
import AppleProductTypes

let package = Package(
    name: "WinnerRoom",
    platforms: [.iOS("16.0")],
    products: [
        .iOSApplication(name: "WinnerRoom", targets: ["AppModule"],
            bundleIdentifier: "cn.winnerclub.room.pilot", teamIdentifier: nil,
            displayVersion: "0.11.0", bundleVersion: "2",
            appIcon: .placeholder(icon: .star),
            accentColor: .presetColor(.green),
            supportedDeviceFamilies: [.phone, .pad],
            supportedInterfaceOrientations: [.portrait, .landscapeLeft, .landscapeRight],
            capabilities: [.camera(purposeString: "扫描社长当面展示的协作室邀请码")],
            additionalInfoPlistContentFilePath: "Info.plist")
    ],
    targets: [.executableTarget(name: "AppModule",path:".",exclude:["Info.plist"])]
)
