# Beryl 7 网络来源新增「Wi-Fi 中转」— 实现与验证报告（2026-12-28）

> 对象：GL-MT3600BE（Beryl 7，官方 OpenWrt 25.12.7，LAN 192.168.10.1，广播 RA-5G / RA-2.4G）+ 统一管理台 APK v2.8（v2.6 起无口令，v2.8 优化旧版 CGI 提示）。
> 约束遵守：只改 Beryl 7 与 APK；未触碰 NAS 主软路由 192.168.50.2 与猫猫云测试机 192.168.50.180；本报告不含任何密码、订阅链接、token。

## 0. 结论摘要（先看这里）

| 项目 | 状态 |
|---|---|
| 路由器端 API（扫描 / 连接 / 断开 / 记住网络 / 自动顺序 / 同频处理 / 回滚 / captive portal） | 已完成，离线仿真测试 **94 项全部通过**（真实 `/bin/sh` 运行 CGI，mock 掉 OpenWrt 命令；含无口令直连与非局域网 403 用例） |
| APK v2.8（三来源并列 + Wi-Fi 中转详情 + 扫描/连接/已保存/设为优先/断开/自动顺序，**无需任何口令**） | 已完成并构建（`dist/MMT-Portal-v2.8.apk`，162 KB，签名校验通过）；在真实平板（华为 BTV-W09）上连本地 mock API 走通全部界面流程（含无口令回归），并修复了 1 个扫描回调判断写反的 Bug |
| **真机 Beryl 7 部署与验收七项** | **未执行**：验证期间 Beryl 7 不在可访问网络（本机与平板均连 Galph_5G / 192.168.50.x，周围扫描不到 RA-5G / RA-2.4G 广播，192.168.10.1 的 22/80 端口无响应），无法在 RA-5G 内操作，也未在未备份的情况下盲改无线配置 |

因此下文第 3、4 节严格区分「仿真已实测」与「真机待实测」。

## 1. 接口方式（实测结论）

与现有「网线 WAN / USB 共享」切换保持同一套接口：**Beryl 7 本机 uhttpd CGI，同源 JSON API** `POST /cgi-bin/beryl-switch-api`（文件 `/www/cgi-bin/beryl-switch-api`，root 执行；**不设口令**，个人使用开箱即用；仅保留零输入防护：写操作只接受来自 192.168.10.x 局域网的请求，非局域网返回 403 `not_in_lan`，状态读取不限制）。

CGI 内部按用途调用 Beryl 7 自身工具（不依赖手机）：

| 用途 | 方式 |
|---|---|
| 读取/写入无线与网络配置（`wwan_sta`、`wwan`、metric、记住的上游） | `uci`（`/etc/config/wireless`、`/etc/config/network`、`/etc/config/beryl_switch`） |
| 重载无线 / 拉起 wwan 接口 / 查询接口状态 | `ubus call network.wireless reload`（有 `wifi` 命令时用 `wifi reload`）、`ubus call network.interface.wwan up|down`、`ubus call network.interface.wwan status` |
| 扫描上游 Wi-Fi | `iwinfo <ifname> scan`（Beryl 7 无线接口），按 SSID+频段去重、按信号降序 |
| 射频与接口映射 | `iw dev`（`phy#N` → `radio0/radio1`，`type AP|managed`） |
| 密码错误/关联拒绝判定 | `logread` 匹配 `4-Way Handshake failed / WRONG_KEY / pre-shared key may be incorrect / ASSOC-REJECT / AUTH-REJECT` |
| 上游是否 captive portal | 临时 `ip route add <探测IP>/32 via <wwan 网关> dev <wwan 设备>` 后 `wget -S` 访问 `connectivitycheck.gstatic.com/generate_204`（204/30x/200+Location 判定），结果缓存 20 秒 |
| 出口 IP | 按设备缓存 20 秒（缓存记录 dev，切换后自动失效重测） |
| 三来源切换 | 统一 `uci set network.<iface>.metric`（目标 10，其余顺延 20/30）+ `uci commit network`，等待默认路由切到目标设备并校验出口 IP，失败自动回滚 |

为什么不用 LuCI RPC / SSH：Beryl 7 是官方 OpenWrt 25.12.7，uhttpd CGI 与现有 USB/网线切换完全一致（同一个 API、同一套鉴权、同一个 metric 机制），无需 rpcd 授权和额外会话；手机端只发 JSON，不依赖 LuCI 页面结构。
说明：该接口方式在离线仿真（真实 CGI 脚本 + mock 命令）与 APK 端到端（mock 服务）已验证；**在真机 Beryl 7 上的首次运行待第 4 节的部署步骤完成后确认**。

## 2. 双频处理

设计：
- 广播 RA-5G 的射频由 `ap_radio_main` 判定；上游 SSID 同时存在 2.4G/5G 且未指定频段时，`band=auto` **优先选 2.4G**（上游走 2.4G、RA-5G 继续广播 5G，避免同频段 STA+AP 共存）。
- 只能同频段时（例如上游只有 5G）：STA 落在广播 5G 的同一射频，AP 信道跟随上游信道（记录 `ap_radio_changed / ap_changed_radio / ap_orig_channel`），连接后 `ap_ok_check` 校验 RA-5G 仍在广播；若 AP 丢失则自动回滚到上一份 STA 配置并恢复信道。
- 页面与接口状态返回 `same_band`、`dual_band_warn`、`ap_ok`；同频时给出明确提示（含 DFS 信道需等待雷达检测约 60 秒），不静默降级。

仿真实测结果（mock 环境）：
- 选 `Galph`（2.4G）→ STA 落在 `radio0`，广播 RA-5G 的 `radio1` 不受影响，无同频告警。
- 选 `Galph_5G`（仅 5G）→ STA 落在 `radio1`，返回 `same_band=true` 与同频告警；AP 信道跟随上游 56；模拟 AP 丢失时自动回滚，恢复上一 STA 与信道，状态 `ap_ok=true`。
- 断开后 AP 校验通过、信道恢复。
真机实测：**待执行**（见第 4 节验收项 ②③⑥）。

## 3. 验收七项

| # | 验收项 | 状态 | 依据 / 说明 |
|---|---|---|---|
| ① | 手机连 RA-5G 打开网络来源页，三来源都在，Wi-Fi 中转显示「未连接」 | 界面与仿真已验证；真机待验 | 仿真初始状态：三来源 `wan/usb/wwan`，wwan 标签「Wi-Fi 中转」，`connected=false`、显示未连接；平板 mock 截图 `screenshots/beryl7-wifi-disconnected.png`（未连接态）；正式包在非 RA-5G 下正确弹出「需要连接 RA-5G」提示（`screenshots/beryl7-need-ra5g.png`） |
| ② | 扫描列出家里 Wi-Fi，选一个输密码连接成功，页面显示上游 SSID、信号、IP | 界面与仿真已验证；真机待验 | 仿真扫描 9 个网络按信号降序、频段/加密标注；连接 `Galph_5G` 成功返回 SSID/信号/IP；平板截图 `beryl7-wifi-scan.png`、`beryl7-wifi-connect-dialog.png`、`beryl7-wifi-connected.png`、`beryl7-wifi-relay-detail.png` |
| ③ | 切到 Wi-Fi 中转，拔网线/USB，仅靠中转上网，出口 IP 为上游网络，Mihomo 分流生效 | **未实测（真机）** | 仿真已验证：`switch target=wwan` 后 metric 重排、默认路由切到 wwan、出口 IP 变为上游出口；`wan_up=false, usb_up=false` 时仍以 wwan 为活动来源。真机需在 RA-5G 内执行 |
| ④ | 切回网线/USB 正常；自动模式拔当前上行自动落到下一种 | 仿真已验证；真机待验 | 仿真：`order usb,wan,wwan` → 活动 usb；拔 USB → 落 wan；再拔网线 → 落 wwan；`restore` 一键恢复切换前 metric/mode/order |
| ⑤ | 重启 Beryl 7，中转自动重连记住的上游，RA-5G 正常广播 | **未实测（真机）** | 实现：上游配置写入 `/etc/config/wireless`（`wwan_sta`，随 `sysupgrade.conf` 保留），记住的网络在 `/etc/config/beryl_switch`；重启后 netifd/wireless 自动拉起 STA 与 wwan DHCP。需真机重启验证 |
| ⑥ | 测速：中转上行下 RA-5G 测一次，对比手机直连上游 Wi-Fi，注明上游频段与广播频段 | **未实测（真机）** | 需真机按第 4 节步骤测速并回填 |
| ⑦ | 断开中转后 RA-5G 仍正常，网线/USB 不受影响 | 仿真与界面已验证；真机待验 | 仿真：断开删除 `wwan_sta`、恢复 AP 信道、校验 RA-5G 广播、默认路由回落；平板 mock 截图 `beryl7-wifi-disconnected.png` |

界面流程（平板 + mock API，正式界面代码）已实际点通：进入页面 → 扫描 → 选网 → 输入密码连接（含同频提示）→ 详情卡片（SSID/信号/频段信道/射频/IP/网关/延迟/在线时长/告警）→ 已保存网络（一键重连/删除）→ 设为优先确认（备份/校验/回滚说明）→ 断开中转确认 → 未连接态；并在该过程中修复扫描回调鉴权判断写反导致的「一直正在扫描」问题。

## 4. 真机部署与验收步骤（待执行）

1. 电脑网线接 Beryl 7 的 LAN 口（或连 RA-5G），运行 `sh beryl7-switch/deploy.sh`（自动上传并在 Beryl 7 上执行 `install.sh`，先备份配置），看到 `INSTALL_OK` 后确认依赖 `iwinfo/iw/jsonfilter` 均 ok；也可手动把 `beryl7-switch/dist/beryl7-switch-pkg-*.tgz` 传到路由器解压后执行 `sh beryl7-switch/install.sh`。
2. 备份确认：`/etc/beryl-switch/backup/` 下应存在 `network.install-<TS>`、`wireless.install-<TS>`、`firewall.install-<TS>`、`sysupgrade.conf.<TS>`、`wireless.orig`。
3. 平板安装 `android-portal/dist/MMT-Portal-v2.8.apk`，连接 RA-5G，打开「软路由 → Beryl 7 → 网络来源设置」，直接使用，无需输入任何口令。
4. 逐项执行验收 ①–⑦：扫描并连接上游（先测 2.4G 的 SSID，再测 5G 同频）；切到 Wi-Fi 中转并拔网线/USB 验证出口 IP 与 Mihomo 分流；切回与自动回落；重启 Beryl 7 看重连与 RA-5G 广播；测速（记录上游频段与广播频段）；断开中转。
5. 记录测速数字与双频实测结论，回填本报告第 2、3 节。

## 5. 备份在哪

路由器 Beryl 7 上，`/etc/beryl-switch/backup/`（目录 700）：

| 文件 | 内容 |
|---|---|
| `network.install-<TS>` / `wireless.install-<TS>` / `firewall.install-<TS>` / `sysupgrade.conf.<TS>` | `install.sh` 安装前对将触碰配置的原始备份 |
| `wireless.orig` | 安装时去掉 `wwan_sta` 的无线基线配置，断开中转失败时作为最后回滚 |
| `wireless.pre-connect-<TS>` / `wireless.pre-disconnect-<TS>` | 每次连接 / 断开中转前的无线配置 |
| `latest.meta` / `latest.network` / `network.<TS>` | 每次切换 / 模式 / 顺序变更前的 metric、mode、order 与 network 配置（「恢复到切换前」读取它） |

手机端：没有任何本机口令；上游 Wi-Fi 密码只发往 Beryl 7，不落手机文件、不进日志；路由器上记住的上游存 `/etc/config/beryl_switch`（600），`wifi_saved` 不返回密码。旧版本遗留的 `/etc/beryl-switch/passcode` 会被新 CGI 忽略，`install.sh` 会顺手删除。

## 6. 改动文件清单

- 路由器端：`beryl7-switch/cgi/beryl-switch-api`、`beryl7-switch/install.sh`、`beryl7-switch/www/beryl-switch/index.html`（文案与模式/顺序展示）
- 离线仿真：`beryl7-switch/test/run-cgi-tests.py`、`beryl7-switch/test/mock/`（mock 命令 + 14 组场景，93 项断言）
- APK：`android-portal/app/java/com/ralprong/mmtportal/BerylSwitchClient.java`（新增）、`BerylNetworkPage.java`（重写）、`MainActivity.java`、`PresetDevices.java`、`app/AndroidManifest.xml`、`build.sh`（版本 2.8 / versionCode 10）
- 产物：`android-portal/dist/MMT-Portal-v2.8.apk`
- 截图：`android-portal/screenshots/beryl7-*.png`（8 张，来自真实平板 + mock API）
- 文档：`android-portal/README.md`（追加 v2.6 章节）、本报告
