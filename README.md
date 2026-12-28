# beryl7-wifi-relay

GL-MT3600BE（Beryl 7，OpenWrt 25.12.7）「网络来源」统一管理 + 统一管理台 APK。

## 目录
- `beryl7-switch/`：路由器端（`cgi/beryl-switch-api`、`www/beryl-switch/index.html`、`install.sh`、`deploy.sh`、离线包 `dist/`）
  - 三种上行：网线 WAN / USB 共享 / Wi-Fi 中转，统一 `uci network.<iface>.metric` 切换，失败自动回滚
  - 无口令（仅允许 192.168.10.x 局域网写操作）
- `android-portal/`：统一管理台 Android 客户端源码（纯 aapt2/javac/d8 构建，`./build.sh`），成品在 `dist/`
- `beryl7-wifi-relay-2026-12-28.md`：实现与验证报告

## 部署路由器端
电脑连 RA-5G 或网线接 Beryl 7 LAN：
```sh
sh beryl7-switch/deploy.sh
```
或手动：把 `beryl7-switch/dist/beryl7-switch-pkg-*.tgz` 传到路由器 `/tmp` 解压后 `sh beryl7-switch/install.sh`。

## 构建 APK
```sh
cd android-portal && ./build.sh   # 需要 Android SDK (android-34, build-tools 36.0.0) + JDK
```
