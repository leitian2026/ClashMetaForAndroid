> 合并上游时这里没写清，可查 docs/custom/ 对应编号旧文档，事实补回这里，写短。改代码、写文档不照旧文档做。
# 上游文件合并清单

以上游新文件为底，按表恢复挂钩。

|上游文件|对应功能编号|风险|冲突时怎么办|
|---|---|---|---|
|`.github/workflows/build-debug.yaml`|#2 #3 #4 #5 #14 #18 #20 #40 #54|中|详见下方“细节”。|
|`.github/workflows/build-pre-release.yaml`|#2 #3|中|以上游为底：只留 workflow_dispatch、预下载 Gradle|
|`gradle.properties`|#175|低|保留 `kotlin.daemon.jvmargs=-Xmx3g`，无需 `-Xss`。|
|`core/src/main/golang/native/tunnel.go`|#1 #7 #37 #147 #185|低|healthCheck 开头重加 ipdelay.TestNode(name) 分支（#1），重加 ipdelay.TestGroup(name) 和 queryTunnelState 里的 current 字段（CurrentSet()、currentNode / curre…|
|`core/src/main/golang/native/connections.go`|#8 #15 #46 #101|低|重加 queryCustomConnections 的自定义分派和 closeCustomConnection 的自定义关闭分支；#101 在 CANCEL_IPTEST 前加 CAN详见旧文档对应编号|
|`core/src/main/golang/native/tunnel/proxies.go`|#1 #21 #55 #169|低|重加 CUSTOM 行|
|`core/src/main/golang/native/config/load.go`|#1 #22|低|重加 ipdelay.CaptureConfig(...)（#1）、紧跟其后的 ipdelay.CaptureProviders(rawCfg.ProxyProvider)（#1），和后面的 ipdelay.CaptureDNS(rawCfg.DNS)（#22）|
|`core/src/main/golang/native/delegate/init.go`|#7|低|重加 ipdelay.InstallSocketHook(home)（必须在上游给 DefaultSocketHook 赋值之后；home 是 Init 的第一个参数，用来定位 #10详见旧文档对应编号|
|`core/src/main/java/com/github/kr328/clash/core/model/Proxy.kt`|#1 #21|低|重加 ipDelays、delayAt|
|`core/src/main/java/com/github/kr328/clash/core/model/TunnelState.kt`|#7 #37 #147|低|重加 current* 参数（currentNode / currentIp / currentCountry / currentIps / currentMore）、CurrentI详见旧文档对应编号|
|`design/src/main/java/com/github/kr328/clash/design/component/ProxyView.kt`|#1 #12 #55 #151|高|重做 #1 IP 行绘制与高度，按 #12 显示测速时间；#1 五处挂钩：ipTestButton、onTouchEvent、attach/detach、标题让位、onDraw 末尾 draw；勿硬合；IP 行国旗改用 ProxyIpCardCountry.text（国旗加国家名）；#55 IP 后接端口（IpAddressText.of），带端口的行用 ipTextFitPaint|
|`design/src/main/res/layout/design_main.xml`|#7 #8 #20 #21 #22 #32 #53 #168 #174 #180|中|详见下方“细节”。|
|`design/src/main/res/layout/design_proxy.xml`|#169 #180|低|顶部工具栏新增 carrier_switch_view，位于 ⚡ 左侧；#180 在它左侧新增 proxy_ip_source_view；返回栏的 layout_toStartOf 指向最左侧入口；底部悬浮测速按钮不变。|
|`service/src/main/java/com/github/kr328/clash/service/StatusProvider.kt`|#174 #180|低|保留 #174 的 import、call()、serviceRunning setter 挂钩；#180 停止分支清 CoreLoadedState，call() 加 proxyIpSource 分支。|
|`service/src/main/java/com/github/kr328/clash/service/clash/module/ConfigurationModule.kt`|#180|低|详见下方“细节”。|
|`design/src/main/java/com/github/kr328/clash/design/MainDesign.kt`|#7 #8 #20 #21 #22 #32 #35 #53 #146 #174 #180 #185|低|详见下方“细节”。|
|`design/src/main/java/com/github/kr328/clash/design/ProxyDesign.kt`|#1 #169 #180 #185|低|carrier_switch_view 和 proxy_ip_source_view 分别打开对应配置页；保留长按提示；#1：Request.IpTest、ipTest 字段、ipTest.add 包住 ProxyAdapter、updateTestedNode、endNodeIpTest。|
|`design/src/main/java/com/github/kr328/clash/design/adapter/ProxyAdapter.kt`|#1|低|重加 ipTestClicked、ipTesting 和 onBind 里的 bindIpTest 一行。|
|`app/src/main/java/com/github/kr328/clash/ProxyActivity.kt`|#1 #185|低|重加 Request.IpTest 分支（healthCheck 节点名，再只刷新该卡片）。|
|`design/src/main/java/com/github/kr328/clash/design/MetaFeatureSettingsDesign.kt`|#6 #16|低|重加 geoSiteDownload() 一行（#16 起它一次加 GeoSite / GeoIP / ASN 三块）；四种导入项的说明入口也在此恢复|
|`app/src/main/java/com/github/kr328/clash/MainActivity.kt`|#6 #7 #8 #20 #21 #22 #35 #53 #168 #174 #180|低|详见下方“细节”。|
|`service/src/main/java/com/github/kr328/clash/service/clash/module/DynamicNotificationModule.kt`|#7 #35 #176|低|恢复 `queryTrafficNow()` 的 #176 合并显示；保留 `NodeIpText`、`NodeIpNotifier`、`nodeIpChanged`，仅显示 IP 时订阅事件；流量刷新仅开关开且亮屏时每 5 秒。|
|`service/src/main/java/com/github/kr328/clash/service/store/ServiceStore.kt`|#176|低|新增 `showIp` 布尔设置，默认开启。|
|`service/src/main/java/com/github/kr328/clash/service/TunService.kt`|#176 #181|低|#176 选择条件改为 `dynamicNotification || showIp`；#181 两处 `accessControlPackages` 外包 `CloneAppKey.packages()`。|
|`service/src/main/java/com/github/kr328/clash/service/ClashService.kt`|#176|低|选择条件改为 `dynamicNotification || showIp`。|
|`service/src/main/java/com/github/kr328/clash/service/clash/module/SuspendModule.kt`|#53|低|详见下方“细节”。|
|`service/src/main/java/com/github/kr328/clash/service/ClashManager.kt`|#7 #8 #15 #158 #168 #169 #180 #185|低|详见下方“细节”。|
|`service/src/main/java/com/github/kr328/clash/service/remote/IClashManager.kt`|#8 #15 #158 #168 #169|低|详见下方“细节”。|
|`app/src/main/java/com/github/kr328/clash/AccessControlActivity.kt`|#181|低|`.sortedWith` 前加 `.plus(CloneApps.load(...))`，加 import。|
|`service/src/main/java/com/github/kr328/clash/service/clash/module/AppListCacheModule.kt`|#181|低|`notifyInstalledAppsChanged` 前并入 `CrossUser.query()` 分身 uid；`run()` 改 `select`（包广播或 `CloneAppWatcher.changed`）并 try/finally 注销回调。|
|`app/src/main/AndroidManifest.xml`|#8 #17 #20 #21 #22 #46 #156 #169 #180|中|详见下方“细节”。|
|`app/src/main/java/com/github/kr328/clash/ProvidersActivity.kt`、`design/src/main/java/com/github/kr328/clash/design/ProvidersDesign.kt`、`design/src/main/java/com/github/kr328/clash/design/adapter/ProviderAdapter.kt`|#46|低|重加 CUSTOM 行|
|`app/src/main/java/com/github/kr328/clash/FilesActivity.kt`|#46 #50|低|OpenFile 分支：EditorActivity.canOpen(...) 为真就 startActivity(EditorActivity.intent(..., uuid, "详见旧文档对应编号|
|`design/src/main/res/layout/adapter_profile.xml`|#47 #53 #55 #179|中|保留 edit、configSize；类型与大小分开，间距 14dp。|
|`design/src/main/java/com/github/kr328/clash/design/adapter/ProfileAdapter.kt`|#47 #179|低|保留 #47 的 onEditClicked；绑定对应 config.yaml 大小，按 1024 进位及两位小数格式化后赋给 configSize。|
|`design/src/main/java/com/github/kr328/clash/design/ProfilesDesign.kt`|#47|低|Request 加 EditConfig(profile)；创建 ProfileAdapter 时多传一个 lambda（requests.trySend(Request.EditCo详见旧文档对应编号|
|`app/src/main/java/com/github/kr328/clash/ProfilesActivity.kt`|#47 #50|低|when 里加 EditConfig 分支：startActivity(EditorActivity.intent(this@ProfilesActivity, "${uuid}/co详见旧文档对应编号|
|`core/src/main/cpp/CMakeLists.txt`|#7|低|add_library 源文件末尾加 custom_bridge.c|
|`core/src/main/golang/go.mod`|#79 #80|中|详见下方“细节”。|
|`app/src/main/java/com/github/kr328/clash/MainApplication.kt`|#16 #21|低|onCreate() 里 extractGeoFiles() 后重加一行 GeoFileKeeper.restoreAfterUpdate(this)（#16），在 onCreate(详见旧文档对应编号|
|`design/src/main/java/com/github/kr328/clash/design/AppSettingsDesign.kt`|#17 #176|低|保留 `customBackup()` 挂钩；在“显示流量”下增加独立“显示 IP”开关，运行中禁用。|
|`service/src/main/java/com/github/kr328/clash/service/ProfileProcessor.kt`|#27 #28 #56 #169 #170 #173 #180 #183|低|详见下方“细节”。|
|`service/src/main/java/com/github/kr328/clash/service/remote/IProfileManager.kt`|#183|低|新增参数，回调仍置末尾。|
|`service/src/main/java/com/github/kr328/clash/service/ProfileManager.kt`|#183|低|透传新参数。|
|`app/src/main/java/com/github/kr328/clash/LogsActivity.kt`|#31|低|setContentDesign(design) 后加一行 LogLevelControl.attach(this, design)；加一个 import|
|`design/src/main/res/layout/design_logs.xml`|#31|低|在 delete_view（三横线）左边加 log_level_view（ 起是显示当前级别文字的 TextView，原来是图标 ImageView）；标题栏的 layout_toSt详见旧文档对应编号|
|`design/src/main/java/com/github/kr328/clash/design/OverrideSettingsDesign.kt`|#31 #184|低|删掉"日志级别"那一个 selectableList（换成一行 CUSTOM 注释）；入口搬到日志页；#184 加 1 行调用和 import|
|`core/src/main/java/com/github/kr328/clash/core/model/ConfigurationOverride.kt`|#184|低|末尾加 autoTestInterval 一个字段。|
|`build.gradle.kts`|#44|低|详见下方“细节”。|
|`design/src/main/res/layout/design_about.xml`|#44|低|内层竖向 LinearLayout（App 名字和版本号那一层）的 layout_width 由 match_parent 改成 0dp，加 layout_weight=1，版本号太长详见旧文档对应编号|
|`service/src/main/java/com/github/kr328/clash/service/ProfileWorker.kt`|#53 #180|低|completed()/failed() 记录订阅结果；#53 按闹钟 extra 中的次数执行有限重试；#180 每次更新失败（含静默重试）均记录。|
|`design/src/main/java/com/github/kr328/clash/design/view/LargeActionCard.kt`|#57 #180|低|详见下方“细节”。|
|`design/src/main/res/layout/component_large_action_label.xml`|#180|低|尾部增加默认隐藏的开关控件，标题行加“清除”；文本区使用权重宽度，避免开关显示时溢出。|
|`design/build.gradle.kts`|#87|低|增加 libs.kotlin.serialization.json 依赖，供配置检查页将最近一轮 IpTestReport 编码 / 解码为本地 JSON；不改插件、构建任务或其他依赖|



## 细节
### `.github/workflows/build-debug.yaml`
仅 workflow_dispatch；预下载 Gradle/geo、签名、arm64、上传；保留补丁应用（#20）、产物命名（#40）、删除文件清理（#54）
### `core/src/main/golang/native/tunnel.go`
重加 ipdelay.TestGroup、TestNode（#1）、current* 与 reach（#37）；#147 加 reachReason/reachAt
### `design/src/main/res/layout/design_main.xml`
以上游新版为底，按 #7 重做：新增变量 customIp、包住 App 名字并加红字 custom_geosite_notice、代理卡片 subtext 改成带 customIp、删掉代理卡片的 visibility；#8 在"日志"标签前加"连接"标签，#20 在它后面再加"底层连接"标签（Request.OpenMux），#21 在"日志"标签前再加"错误与诊断"标签（Request.OpenErrors），#22 在"错误与诊断"标签前再加"配置检查"标签（Request.OpenConfigCheck）；#32 在顶部（logo + App 名字）那一行末尾加右上角的 ImageView（@+id/custom_more，三点图标，48dp）；同时把包住 App 名字的 LinearLayout（#7 加的那层）改成 layout_width=0dp + layout_weight=1（原来是 wrap_content）；#180 在问题卡片后加国家 IP 更新卡片（@+id/custom_proxy_ip_card，默认 gone，图标 ic_baseline_sync）
### `design/src/main/java/com/github/kr328/clash/design/MainDesign.kt`
重加 customCards/setCustomCards、customIssuesFeed 和 customMenu 挂钩；Request 保留 #8/#20/#21/#22 页面入口；#180 tickUptime 更新卡片年龄，开关经 Request.SetProxyIpEnabled 转发
### `app/src/main/java/com/github/kr328/clash/MainActivity.kt`
重加 fetch() 的 setCustomCards(...)、customNodeIpEvents() 与 select 订阅；恢复 #8/#20/#21/#22 页面入口；#35 ticker 仅在前台运行；#180 首次 fetch 前经 ProxyIpSourceRemote 读开关，切换时 IPC 写入并回显；#168 ActivityStart 调 retryFailedNetworkIdentity()
### `service/src/main/java/com/github/kr328/clash/service/clash/module/ConfigurationModule.kt`
标记 CoreLoadedState，触发 #180 补跑及恢复选择跟随；release/apply 后补跑 target。
### `service/src/main/java/com/github/kr328/clash/service/clash/module/SuspendModule.kt`
启动、亮灭屏、配置载入后经 SORT_ISSUES 推送 isInteractive
### `service/src/main/java/com/github/kr328/clash/service/ClashManager.kt`
queryTunnelState() 开头加 NodeIpNotifier.start(context)；加 queryCustomConnections(sort: Int, filter: String) / closeCustomConnection(id: String) 两个实现（#8 #15）；#158 通过现有 Clash.subscribeLogcat() 和 ILogObserver 转发下载进度事件；#169 加 applyCarrierSwitch()（服务侧同一套映射）；#180 patchSelector 成功后调用 ProxyIpSourceRerun.onProxySelectionChanged（服务进程挂钩）。#168 加 retryNetworkIdentity()。
### `service/src/main/java/com/github/kr328/clash/service/remote/IClashManager.kt`
重加 queryCustomConnections(sort: Int, filter: String): String 和 closeCustomConnection(id: String): Boolean；#158 加带 ILogObserver 的下载进度请求；#169 加应用缓存映射的远程方法。#168 加 retryNetworkIdentity()。
### `app/src/main/AndroidManifest.xml`
在 LogsActivity 前登记 .custom.ConnectionsActivity、BackupActivity（必须带 BackupTranslucentTheme）、MuxActivity、ErrorsActivity、ConfigCheckActivity、SavedIpActivity（label=saved_ip_title）、EditorActivity（configChanges 含 orientation|screenSize|...）、CarrierSwitchActivity 和 ProxyIpSourceActivity（#180，configChanges 含 orientation|screenSize|...）
### `design/src/main/res/layout/adapter_profile.xml`
以上游为底：<data> 加 edit；elapsed_view 右移并指向 edit_view；在其与 2dp 分隔线间加铅笔 FrameLayout（onClick="@{edit}"）。
### `core/src/main/golang/go.mod`
将 github.com/metacubex/http、github.com/metacubex/quic-go、github.com/metacubex/tls、golang.org/x/sys 提升为直接依赖，保持已核对版本（http v0.2.1、tls v0.1.10、x/sys v0.30.0、项目锁定的 quic-go）；上游更新时先核对 http3 API 和版本，再调整 go.sum。
### `service/src/main/java/com/github/kr328/clash/service/ProfileProcessor.kt`
apply()：异常包装（#27）、File 历史（#28/#56）；#180 用 keepHistory/beforeApply 和不可变快照；#183 的 fetchSubscription 参数位于 beforeApply 之前，保留尾随回调兼容；delete() 清历史、快照、映射；release()/apply() 清 pending 后补跑 target。

### `build.gradle.kts`
重加 queryConfigProperty 后面的 customRev（读 CUSTOM.md 的"当前版本："那一行，取最后的 r<数字>），release 构建类型里的 versionNameSuffix = customRev，debug 构建类型里的 versionNameSuffix 改成 ".debug$customRev"（后缀必须放在构建类型里，才会排在变体后缀 .Alpha / .Meta 的后面）
### `design/src/main/java/com/github/kr328/clash/design/view/LargeActionCard.kt`
subtext 的 setter 里，binding.subtextView.text = value 改成 binding.subtextView.text = com.github.kr328.clash.design.custom.CheckMark.paint(context, value)（首页代理卡片的 ✓ 绿 / ✗ 红）；#180 增加默认隐藏的尾部开关和 setClearAction，仅国家 IP 卡片用

## Mihomo 补丁

`0007-test-less.patch`（#24）须在 0006 后打。
`0004-lookup-fresh.patch` 新增 `dns/fresh.go`；依赖锁定 mihomo 的 `Resolver.exchangeWithoutCache`、`msgToIP`。升级前 dry-run。

