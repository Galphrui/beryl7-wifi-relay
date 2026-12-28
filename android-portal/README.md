# 统一管理台 Android 客户端（MMT Portal）v2.4 · 原生界面

把 NAS 上的「统一管理台 / 门户」及全部管理入口装进 Android 应用：**主界面为原生 UI**（原生登录、底部导航、原生卡片/状态面板/模式切换/节点监控/设置），直接调用门户 API 与软路由 Mihomo API；只有第三方页面（LuCI、猫猫云官方插件、noVNC、GT远程开机、子路由器、博客、控制台等）才用「应用内原生工具栏 + WebView」打开，**全程不跳转外部浏览器**。

- 应用名：**统一管理台**
- 包名：`com.ralprong.mmtportal`
- 版本：2.4（versionCode 6）— 修复横屏平板下应用内查看器页面比例异常：宽屏（横屏且宽 ≥ 720dp）统一使用 1100px 桌面视口，响应式站点渲染桌面/平板布局（博客左侧栏、插件/LuCI 桌面排版），竖屏保持原 viewport
- 已构建安装包：`dist/MMT-Portal-v2.4.apk`（122 KB，minSdk 24 / targetSdk 34，已签名；v2.0/v2.1/v2.2/v2.3 保留在同目录）
- SHA-256：`6923883f405e141099526ad4630660513c9fff86d0dcbb4d645dadf0ef628675`
- 签名证书：`CN=RalphRong, OU=MMT, O=Personal, L=Home, C=CN`（与 v1 相同 keystore，可直接覆盖升级）
- 构建方式：纯命令行（aapt2 + javac + d8 + zipalign + apksigner），**不依赖 Gradle / AndroidX / Kotlin**，源码全部为 Java（`app/java/com/ralprong/mmtportal/`）。

## 界面结构

```
MainActivity（单 Activity，三层叠加：shell 主壳 / connect 连接与登录层 / viewer 应用内页面查看器）
├─ 顶栏：统一管理台 + 平台 host、WiFi 芯片（点击弹 WiFi 与网络面板）、刷新
├─ 内容区：当前 Tab 页面
└─ 底部导航（5 个原生 Tab）
   ├─ 首页 HomePage       快捷启动（软路由 / 个人博客）+ 当前状态摘要 + 门户卡片入口（2 列网格，窄屏 1 列）
   ├─ 状态 StatusPage     模式与切换记录 / 出口检测 / 组件健康（adapter、plugin_adapter、plugin）/ 猫猫云 GUI 暂停恢复 / 容器服务 / 网络探测
   ├─ 模式 ModesPage      自动回退总开关（默认关闭）+ cat / mihomo / plugin 三模式卡片 → 切换计划弹窗（风险、步骤、勾选确认）→ dry-run 演练 / 真实切换 → 结果与日志弹窗
   ├─ 监控 MonitorPage    直连 Mihomo API：版本/模式/tproxy、实时上下行速率与累计、内存、节点链路、代理组与节点延迟、活动连接 Top、测当前节点延迟 / 全部节点测速
   └─ 设置 SettingsPage   服务器地址（保存并重连）/ 当前用户 / 退出登录 / WiFi 信息与强制绑定 / 子路由器地址（PUT /api/settings）/ 关于
```

- 原生登录页：平台地址 + 访问密码 + 「记住密码并自动登录」，直接 `POST /api/login` 并从 `Set-Cookie` 解析 `mmtest_portal_session` 会话 Cookie 存本机；登录失败（401 密码错误 / 429 尝试过多含 retry_after / 网络错误）在表单内联提示。
- 连接流程：启动时依次探测 已保存地址 → `http://192.168.50.176:18080` → `http://RalphRong.local:18080`；有有效会话 Cookie 直接进首页；否则若开启自动登录则自动提交密码；再否则显示原生登录页；全部不可达显示原生错误页（网络、地址、逐项探测结果、可能原因、重新检测 / 修改服务器地址 / WiFi 设置）。
- 会话：任何 API 返回 401 → 清除本机会话并回到登录页提示“登录已过期”；退出登录调用 `POST /api/logout` 并清除 Cookie 与 WebView Cookie。
- 第三方页面查看器（viewer 层）：顶部原生工具栏（后退 / 标题 + 域名 / 刷新 / 关闭）+ 进度条 + WebView；`setSupportMultipleWindows(false)` 使 `target=_blank` / `window.open` 留在应用内；私有网段自签证书（LuCI 192.168.50.2 等）放行、其他不受信任证书阻止；主框架错误显示应用内深色错误页；支持文件选择上传与 DownloadManager 下载（带 Cookie/UA）；非 http(s) 链接交系统处理。
- 适配：横竖屏切换重建主壳（`onConfigurationChanged` 保留当前 Tab 与缓存数据，重新计算网格列数：内容宽度 ≥ 600dp 用 2 列，否则 1 列；内容最大宽度 980dp 居中）；返回键：查看器网页后退 → 关闭查看器；非首页 Tab → 回首页；否则退出。
- WiFi：沿用 `WifiHelper`，连接 WiFi 时 `bindProcessToNetwork` 强制本应用流量走 WiFi（无外网的局域网 WiFi 也能访问 NAS/软路由）；顶部芯片显示 `● WiFi Galph_5G`；读取 SSID 需定位权限（未授权仅不显示名称）。

## 页面与接口对应

| 页面 / 动作 | 接口 |
|---|---|
| 登录 / 退出 / 当前用户 | `POST /api/login`（解析 Set-Cookie）、`POST /api/logout`、`GET /api/me` |
| 首页卡片、监控密钥等配置 | `GET /api/config`（`groups`、`cards` 按 `order` 排序；`settings.mihomo_api_base/mihomo_secret/mihomo_test_url/mihomo_delay_timeout_ms`） |
| 首页摘要、状态面板、模式页 | `GET /api/status`（`mode`、`armproxy_norm_hash`、`state`、`helper`、`adapter`、`plugin_adapter`、`plugin`、`services`、`backend_probes`、`last_egress`、`server_time`） |
| 快捷启动（软路由 / 博客） | `POST /api/service/start {"name":"openwrt-arm"\|"blog"}` |
| 出口检测（含 429 retry_after 提示） | `POST /api/status/egress` |
| GUI 暂停 / 恢复（带确认弹窗） | `POST /api/gui/pause` / `POST /api/gui/resume` `{"confirm":true}` |
| 模式切换计划 / 执行 | `GET /api/switch/plan?target=cat\|mihomo\|plugin`、`POST /api/switch {"target","dry_run","confirm":true}`（409 plugin_not_ready 展示 message） |
| 自动回退总开关（读取 / 设置） | `GET /api/auto-fallback` → `{enabled, helper_ok}`；`POST /api/auto-fallback {"enabled":true\|false}`（helper 固定动作 `/auto-fallback-on` / `/auto-fallback-off`，写 `/root/mmtest-switch/auto-fallback.enabled`） |
| 子路由地址 | `PUT /api/settings {"sub_router_url":"..."}`（留空恢复默认） |
| 节点监控（直连软路由） | `GET http://192.168.50.2:9090/proxies`、`/providers/proxies`（合并节点类型/存活/历史延迟）、`/connections`（每 2s 轮询差分算速率）、`/configs`、`/version`；`GET /proxies/GLOBAL/delay`、`GET /group/<URLTest组>/delay`（Authorization: Bearer mihomo_secret） |

监控页说明：Mihomo 的节点明细（AnyTLS / Vless 等）不在 `/proxies` 顶层，而在 `/providers/proxies` 的 `providers[*].proxies` 中，App 会把两者合并后再渲染链路、代理组与节点延迟；离开监控 Tab 或 Activity 暂停时停止轮询。

## 自动回退总开关（v2.1，默认关闭）

此前「模式被自动切回 Mihomo」的根因是旧链路 `mmtest-cat-adapter` 的 `maybeFallback()` 不检查当前模式，仅凭自身健康检查连续失败 3 次就直接 `nft -f /switch/switch-to-mihomo.nft`，绕过门户与 helper。现改为**统一受开关控制**：

- 开关状态存于 NAS `/root/mmtest-switch/auto-fallback.enabled`（`1`=开，`0`=关；文件缺失/不可读一律按关闭处理），默认写入 `0`。
- **关闭（默认）**：任何模式、任何健康检查失败情况下都不会触发自动回退或自动切换，规则始终以用户手动选择的模式为准；adapter 日志仅记录 `auto-fallback suppressed: switch is OFF (manual mode preserved)`（最多每 300 秒一条）。
- **开启**：恢复旧行为——adapter 健康检查连续失败 3 次且超过 60 秒去抖后自动切回 Mihomo（仅 `--auto-fallback=true` 的旧链路 adapter 生效；官方插件链路 adapter 始终 `--auto-fallback=false`）。
- 开关实时生效（adapter 每次健康失败时读取文件，无需重启容器）；切换计划弹窗的风险/步骤文案会按开关状态动态生成。
- 网页端（门户「模式切换」页）与 Android App（「模式」页顶部卡片、首页摘要、状态页）均可查看与切换；App 首页摘要显示「自动回退：已关闭（默认，始终以手动选择为准）」。

## 出口检测修复（v2.2）

原实现中门户固定用 `http://192.168.50.178:17892`（猫猫云旧链路 relay）访问 `http://ip.3322.net/`，在官方插件（plugin）模式下必然失败（`URLError`）：relay 仅接受源 `192.168.50.2`，且旧链路依赖猫猫云 GUI 在线。现改为：

- helper 新增固定动作 `POST /egress-probe`：按当前 armproxy 模式选择代理路径，在 OpenWrt 网络命名空间内（源 `192.168.50.2`）探测固定出口 IP 服务（依次尝试 `http://myip.ipip.net/`、`http://api.ipify.org/`，每个目标最多尝试 2 次以容忍瞬时 0 字节响应）：
  - `cat` → 旧链路 relay `192.168.50.178:17892`（HTTP 代理）
  - `plugin` → 官方插件 SOCKS5 `192.168.50.180:7893`
  - `mihomo` → Mihomo 控制器延迟测试（`/proxies/GLOBAL/delay`，不获取出口 IP）
- 门户 `POST /api/status/egress` 调用该固定动作，返回 `{ok, ip, proxy, target, mode, delay_ms?, note?}`；网页端与 App 自动显示实际使用的代理、目标与结果（App 新增「说明」行）。
- 同时恢复猫猫云 GUI 运行（此前暂停 GUI 导致 CatCore 上游无响应、旧链路 relay 超时；恢复后旧链路出口与 adapter 健康均恢复正常）。

## 个人博客证书信任修复（v2.3）

- **现象**：应用内打开「个人博客（RA · RalpRong）」提示“证书不受信任，已阻止访问：crossdesk-nas.tail17f146.ts.net”，页面空白。
- **原因**：博客 `https://crossdesk-nas.tail17f146.ts.net/` 经 Tailscale Funnel 提供，证书链为 `Let's Encrypt YE1 → Root YE → ISRG Root X2 → ISRG Root X1`；平板为 Android 7.0（API 24），系统信任库不含 ISRG Root X1/X2，WebView 报 `SSL_UNTRUSTED`（net_error -202）。原查看器仅放行私网主机与门户主机，因此直接取消并提示。
- **修复**：`onReceivedSslError` 增加判断——仅当主机为 `*.ts.net`、主错误为 `SSL_UNTRUSTED` 且证书签发者 DName 含 `Let's Encrypt` / `ISRG`（即“仅缺少新根证书”而非域名不匹配/过期/自签伪造）时放行；其他不受信任证书仍阻止并提示。
- **验证**：v2.3 真机打开个人博客，不再出现证书提示，页面正常渲染（首页标题 `RA · RalpRong（芮傲）的博客`、首屏 RALPRONG/芮傲 · RA 等内容，截图 26）。该博客为 JS SPA，老平板首次渲染约需 10–20 秒（加载期间显示深色网格背景，属正常）。

## 横屏查看器视口适配（v2.4）

- **现象**：平板横屏（2560×1600 @ 480dpi，CSS 视口约 854×460）下，应用内查看器的页面比例明显异常：
  - 个人博客等响应式站点按手机布局渲染（底部 tab 栏、超大 Hero 标题铺满横屏，像“手机界面被放大”）；
  - 猫猫云插件 / LuCI 等桌面型页面被挤在 854px 宽度内，出现头部重叠、内容裁切。
- **原因**：WebView 使用站点 `meta viewport` 的 `width=device-width`，横屏时布局视口仅 854 CSS px；而博客桌面布局断点为 1024px（64rem），LuCI/插件按桌面宽度设计。
- **修复**：`ViewerClient.onPageCommitVisible` / `onPageFinished` 及 `onConfigurationChanged` 时调用 `applyViewportOverride()`：
  - 横屏且 `screenWidthDp >= 720`：把页面 viewport 设为 `width=1100`（WebView 自动以约 0.78 缩放适配屏幕宽度），站点切换到桌面/平板布局；
  - 竖屏（或窄屏）：恢复站点原始 viewport（记录在 `window.__mmtVp.orig`，无原始 viewport 则移除注入的 meta）；
  - 仅作用于应用内查看器（第三方页面），不影响原生界面与门户网页。
- **验证**：v2.4 真机横屏打开个人博客显示桌面布局（左侧导航栏 + 右侧内容区，比例正常，截图 27）；LuCI 登录页/插件页在 1100 视口下居中正常；原生界面、底部导航与 v2.3 一致。

## 真机验证记录（华为 BTV-W09，Android 7.0 / API 24，2560×1600 横屏，WiFi Galph_5G）

| 场景 | 结果 |
|---|---|
| 覆盖安装启动 | 沿用 v1 会话 Cookie 直接进入原生首页：软路由/博客均“运行中”，模式 `软路由 Mihomo · mihomo`，规则哈希 `af216644e36f…`（截图 03） |
| 首页服务入口 | 门户 `/api/config` 全部分组卡片原生渲染：代理与客户端 / 软路由与网络 / 外部服务，2 列网格，含描述、域名、`原生监控` 标记（截图 04、05） |
| 快捷启动 | 点击软路由「▶ 启动」→ `✓ 软路由：已在运行`（幂等，未中断服务） |
| 运行状态 | 模式/切换记录、出口检测、组件健康（旧链路 adapter 4 项健康 + 出口 IP 216.195.201.134、plugin_adapter、官方插件就绪/已用流量 250.4 GB / 1000.0 GB）、GUI、容器服务、网络探测全部渲染（截图 06–09） |
| 出口检测 | 点击「立即检测出口」→ 门户实测返回失败 `URLError`（目标 `http://ip.3322.net/` 经 `192.168.50.178:17892` 探测失败），App 正确显示“失败 / URLError / 时间”与提示（截图 06） |
| 模式切换 | 点「查看计划并切换…」→ 计划弹窗显示风险、4 条步骤、说明、勾选框；点「仅演练 (dry-run)」→ 弹窗“演练结果 · 成功”并展示 6 行 helper 日志（截图 10–12）；未执行真实切换 |
| 节点监控 | 直连 `192.168.50.2:9090`：Mihomo v1.19.35 / mode global / tproxy 7893、上下行速率、内存 56.9 MB、链路 `GLOBAL → Japan → IEPL1\|日本1\|NF\|x2`、代理组 GLOBAL(Selector) / Japan(URLTest) 与 3 个节点延迟（782 / 587 / 1255 ms 分档着色）、活动连接 Top（截图 13、14） |
| 测速 | 「测当前节点延迟」→ `当前节点延迟：534 ms`；「全部节点测速」→ `测速完成：已更新 3 个节点延迟（1 个组）`（截图 15） |
| 设置 | 服务器地址/当前用户 admin/退出登录、WiFi 信息（Galph_5G、192.168.50.183、-40 dBm、已绑定）、子路由地址（截图 16、17） |
| 子路由地址修改 | 保存原值 → `✓ 已保存：http://192.168.5.1`；清空保存 → `✓ 已保存：http://192.168.5.1/（默认地址）`，门户 overrides 已恢复为无覆盖 |
| 退出登录 + 原生登录 | 退出后显示原生登录页（截图 01）；输入错误密码 → 红字“密码错误，请重试”（截图 02）；输入正确密码 → 进入原生首页；强制停止重启后会话保持直接进首页 |
| 应用内第三方页面 | 监控页「面板」→ 原生工具栏 + MetaCubeXD 完整加载（标题 `概览 - MetaCubeXD · 192.168.50.2`，截图 18）；首页 LuCI 卡片 → 自签证书放行，正常显示 LuCI 登录页（截图 19） |
| 横竖屏适配 | 竖屏下自动切为单列布局，底部导航、顶栏 WiFi 芯片、卡片与状态均正常（截图 20） |

### v2.1 自动回退总开关验证（2026-12-22）

| 场景 | 结果 |
|---|---|
| 默认状态 | `/root/mmtest-switch/auto-fallback.enabled`=`0`；`GET /api/auto-fallback` → `{"enabled": false, "helper_ok": true}`；App 模式页显示「自动回退总开关 · 已关闭（默认）」、首页「自动回退：已关闭（默认，始终以手动选择为准）」（截图 21、22） |
| App 切换开关 | 模式页勾选「允许自动回退」→ `POST /api/auto-fallback {"enabled":true}` 成功，徽章变为「已开启」（截图 23）；取消勾选恢复「已关闭（默认）」；网页端同步变化（截图 24） |
| 关闭状态下不回退 | 门户切到 plugin（hash `bdd6ea62…`）后，旧链路 adapter 连续 3 次 DNS 健康失败，日志出现 `auto-fallback suppressed: switch is OFF (manual mode preserved)`，规则保持 plugin、`fallback=false`，不再被覆盖回 Mihomo |
| 开启状态下回退 | 临时开启后连续失败 3 次，日志出现 `auto-fallback triggered` / `applied switch-to-mihomo.nft`；验证后立即关闭并重启 adapter 清除回退锁存 |
| 状态同步 | 门户 `/api/status` 现以 helper 实际 `mode` 同步 `state.json.mode`，修复自动回退绕过门户后 state 与实际不一致的问题 |

验证结束时现网状态：**plugin 模式**（hash `bdd6ea62…`），自动回退开关 **关闭**。

### v2.2 出口检测验证（2026-12-22）

| 场景 | 结果 |
|---|---|
| 门户接口 | `POST /api/status/egress` → `{"ok":true,"ip":"216.195.201.132","proxy":"猫猫云官方插件（当前模式，经 192.168.50.180:7893）","target":"http://myip.ipip.net/","mode":"plugin"}` |
| App 状态页 | 出口检测卡片显示「正常 / 成功 / 出口 IP 216.195.201.132 / 代理 猫猫云官方插件（当前模式，经 192.168.50.180:7893）/ 目标 http://myip.ipip.net/」（截图 25） |
| App 手动检测 | 点击「立即检测出口」→ `✓ 出口 IP：216.195.201.132`，成功后 5 分钟限频正常生效 |
| 组件健康 | 恢复 GUI 后旧链路 adapter DNS 正常、plugin adapter 出口正常（`egress_ip=213.218.254.2`）；旧链路 egress 在下一轮探测恢复 |
| 约束保持 | 未改动 `openwrt-arm`（StartedAt / Mihomo PID 3163）、`/etc/proxy.nft`、`switch-*.nft`、fw4、ip rule/route、NAS 路由/DNS；helper 仅新增固定动作 `POST /egress-probe`（无任意 URL 参数） |

### v2.3 个人博客证书修复验证（2026-12-22）

| 场景 | 结果 |
|---|---|
| 打开个人博客 | 首页 → 服务入口 → 外部服务 → 个人博客（RA · RalpRong）：无证书错误提示，页面标题与正文正常渲染（截图 26） |
| 证书判定范围 | 仅 `*.ts.net` + `SSL_UNTRUSTED` + 签发者含 Let's Encrypt/ISRG 时放行；私网自签（LuCI）与门户主机沿用原有放行规则，其他不受信任证书仍阻止 |
| 其他页面 | 版本显示 v2.3（versionCode 5），首页/状态/模式/监控/设置正常 |

### v2.4 横屏视口适配验证（2026-12-22）

| 场景 | 结果 |
|---|---|
| 个人博客（横屏） | 打开后自动切换为桌面布局：左侧栏（头像/导航/文章分类）+ 右侧内容区，标题与正文比例正常（截图 27）；修复前为手机布局放大（超大 Hero + 底部 tab 栏） |
| LuCI / 官方插件（横屏） | 1100px 视口下居中显示，登录框与桌面排版正常，无挤压重叠 |
| 原生界面 | 首页 2 列卡片、状态/模式/监控/设置页与 v2.3 一致，版本显示 v2.4 |
| 竖屏回退逻辑 | 竖屏或宽度 < 720dp 时恢复页面原始 viewport（不注入 1100px） |

验证期间约束保持：未改动 `openwrt-arm`（StartedAt / Mihomo PID 3163）、`/etc/proxy.nft`、`switch-*.nft`、fw4、ip rule/route、NAS 路由/DNS；仅执行了门户的 dry-run 演练与出口探测（门户 state 记录 `last_switch=演练`、`last_egress=失败` 为门户自身行为），子路由覆盖已还原。

## 构建

```bash
cd android-portal
./build.sh                 # 默认 VERSION_CODE=6 VERSION_NAME=2.4 → dist/MMT-Portal-v2.4.apk
DEBUG_MODE=1 ./build.sh    # 调试包：dist/MMT-Portal-v2.4-debug.apk（开启 WebView 远程调试）
```

依赖：Android SDK（platforms/android-34、build-tools 36.0.0）、JDK（默认取 Android Studio 自带 JBR）。脚本流程：`aapt2 compile/link → javac -source 8 -target 8 → jar → d8 --min-api 24 → zipalign → apksigner`（keystore `keystore/mmt-release.jks`，alias `mmt`，已 gitignore）。

## 源码结构

```
android-portal/
├─ app/AndroidManifest.xml            权限、版本 2.4（versionCode 6）、MainActivity（singleTop、configChanges、adjustResize）
├─ app/res/                           图标（含 5 个底部导航矢量图标）、深色主题、网络安全配置
├─ app/java/com/ralprong/mmtportal/
│  ├─ MainActivity.java               三层根布局、顶栏/底部导航、连接与登录流程、API 封装、查看器、WiFi/权限/下载
│  ├─ TabPage.java                    页面接口（build/onConfig/onStatus/onShown/onHidden）
│  ├─ HomePage.java                   首页：快捷启动、状态摘要、卡片网格
│  ├─ StatusPage.java                 运行状态
│  ├─ ModesPage.java                  自动回退总开关、模式切换与计划/结果弹窗
│  ├─ MonitorPage.java                节点监控（Mihomo 直连、轮询、测速）
│  ├─ SettingsPage.java               设置
│  ├─ PortalClient.java               门户 HTTP（登录 Set-Cookie 解析、API、Mihomo Bearer 请求、私网判断）
│  ├─ Prefs.java                      SharedPreferences（地址、密码、自动登录、WiFi 绑定、会话 Cookie、配置/状态缓存）
│  ├─ WifiHelper.java                 WiFi 回调、进程绑定 WiFi、SSID/IP/RSSI
│  └─ Ui.java                         配色、圆角/按压/涟漪 Drawable、卡片/徽章/键值行与格式化工具
├─ tools/make_icons.py                生成启动图标 PNG
├─ screenshots/                       真机与网页端截图（27 张，21–24 为 v2.1 自动回退开关，25 为 v2.2 出口检测，26 为 v2.3 个人博客证书修复，27 为 v2.4 横屏桌面布局）
├─ dist/MMT-Portal-v2.4.apk           已签名安装包（v2.0/v2.1/v2.2/v2.3 保留在同目录）
├─ build.sh / README.md
```

## 安装

```bash
adb install -r dist/MMT-Portal-v2.4.apk
```

或把 APK 传到平板直接点击安装（需允许安装未知来源应用）。首次打开请确保设备已连接与 NAS 相同的 WiFi（如 `Galph_5G`），默认门户地址 `http://192.168.50.176:18080`，访问密码为统一门户密码。

## Beryl 7 网络来源与 Wi-Fi 中转（v2.8，versionCode 10；v2.6 起）

Beryl 7（GL-MT3600BE）「网络来源」页新增第三种上行 **Wi-Fi 中转**：Beryl 7 以 STA 模式连上游 Wi-Fi，同时继续广播 RA-5G / RA-2.4G。

- 三来源并列卡片：网线 WAN / USB 共享 / Wi-Fi 中转，显示在线状态、上游 SSID、信号强度、IP、网关、延迟、metric、当前来源；未连接时显示「未连接」。
- 扫描由 Beryl 7 无线接口执行（`/cgi-bin/beryl-switch-api` 的 `wifi_scan`），列出 SSID、频段、信号、是否加密，按信号降序，可下拉刷新；选网输入密码连接（开放网络免密），记住上游后可一键重连或删除。
- 同频段提示：上游与 RA-5G 同在 5G 时明确提示（含 DFS 说明），优先建议上游连 2.4G；captive portal 显示「需要网页认证，连上 RA-5G 后用浏览器打开任意网页登录」，不假装可上网。
- 切换统一用 `uci network.<iface>.metric`（与 USB/网线一致），切换前备份、校验默认路由与出口 IP、失败自动回滚；自动模式顺序默认 网线 > USB > Wi-Fi 中转，可在页面 ↑↓ 调整。
- 断开中转：删除 STA、关闭 wwan、校验 RA-5G 仍广播，失败回滚到安装基线。
- 不在 RA-5G（192.168.10.x）时打开页面会提示先连 RA-5G。
- 无需任何口令，打开即用（Beryl 7 端仅允许 192.168.10.x 局域网调用写操作，零输入）；上游 Wi-Fi 密码只发往 Beryl 7，不落手机文件、不进日志。

路由器端文件在 `../beryl7-switch/`（`install.sh` 安装，仿真测试 `test/run-cgi-tests.py`）；完整报告见 `../beryl7-wifi-relay-2026-12-28.md`。界面截图见 `screenshots/beryl7-*.png`。
