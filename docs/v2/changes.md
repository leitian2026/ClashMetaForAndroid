> 合并上游时，如果这里没写清楚，可以查旧文档 docs/custom/ 里对应编号的文件；查到的事实补回这里，写短。改代码、写文档不要照着旧文档做。
# 功能变更索引

#1｜代理页：每个 IPv4 的测速结果
#2｜构建改为手动
#3｜构建前预下载 Gradle（带重试）
#4｜固定签名（仅 build-debug）
#5｜build-debug 只构建 arm64-v8a
#6｜GeoSite 按地址下载并安装
#7｜当前节点 IP + 国旗（首页代理卡片、状态栏通知；息屏时界面通知推迟到亮屏补一次）
#8｜连接列表页（首页"连接"
#9｜（已删除）首页配置卡片剩余流量和到期时间
#10｜节点 IP 使用记录；息屏时使用记录照常记，界面通知推迟到亮屏补一次（测试：screen_test.go）
#11｜国家缓存持久化：所有国家缓存统一 24 小时有效，内存及磁盘读取均校验期限；节点/IP 键变化时不复用旧值。用户主动测速重新查询出口国家，成功后更新缓存；本轮查询失败不沿用旧国家显示国旗。无定时器、无轮询。测试：country_cache_test.go；网络请求不纳入测试。
#12｜测速结果标注时间
#13｜GeoSite 下载成功后一键重载
#14｜构建前带重试地预下载 geo 文件（仅 build-debug）
#15｜连接页：搜索、排序、全部关闭、少做无用功（r12；数据未变化时跳过解析）
#16｜下载的 geo 文件更新应用后自动恢复；Geo 数据库导入与下载项的说明按钮紧跟标题并留两个字间距，下载按钮旁显示已安装或新下载文件大小
#17｜备份与恢复：持久化数据登记清单及 Check Custom 强制覆盖检查（测试：BackupExtrasRestoreTests.kt）；登记文件 docs/v2/backup-inventory.md。检查脚本、本地导出加密、恢复前副本、逐项恢复等细节见 docs/v2/details/17.md。
#18｜构建时的下载：缓存和重试（仅 build-debug）
#19｜自检脚本 scripts/check-custom.sh：检查 CUSTOM 登记、文档引用与大小限制；告警超大 Kotlin 文件（默认 2500 行，可用 BIG_FILE_LINES 调整）；检查测试源文件列表与 test-custom.yaml 触发路径双向一致。
#20｜底层连接页：每个节点的底层连接数（多路复用有没有生效）（r16，r27 加每个 IP 的开始时间，r156 完善说明与截断提示，r211 改成分组布局并限宽，r3…；数据未变化时跳过解析）
#21｜错误与诊断页（r18，r23 加折叠，r24 修折叠和清除）
#22｜配置检查页（r20，r22 改为同配置只测一次）
#23｜没有 IPv6 的网络里，IPv6 节点的测速超时不算错误（r25）
#24｜网络切换后自动重测一次，并标明结果新旧（r25；可达性重测息屏时推迟到亮屏补一次；测试：screen_test.go）
#25｜配置检查页的 DNS 检查（r25）
#26｜DNS 检查的增强（r26，r32 重排显示）
#27｜保存配置时说清是哪一行，以及"检查配置有没有错"（r26）
#28｜配置历史：保留最近 10 个版本，对比，回滚（r26
#29｜导出诊断包（r26）
#30｜推算最终配置：你的配置上直接标出内核和 App 改了什么（r28，r29 修正归属和锚点，r31 改排序和颜色）
#31｜日志级别搬到日志页（r30）
#32｜首页右上角菜单：备份到坚果云 / 从坚果云恢复（多设备共用）（r35，r36 改
#33｜（已删除）首页网络状况卡
#34｜推送 custom 分支时的快速检查（r39）
#35｜省电：通知栏、首页后台、noteUse（r40；连接页数据未变化时不重复解析；息屏停止可达性探测，亮屏补一次；节点 IP 通知息屏延后到亮屏补一次，使用记录照常记；首页问题卡片（#53）：网络身份、已保存规则、自动切换开关、更新保护四处小文件按“文件名+修改时间+大小”缓存，文件变了才在后台线程重读，核心返回文字和各文件标记都没变时不重新解析、不重绘，见 MainIssuesFeed.kt、StampedCache.kt（CarrierSwitchEnabledStore.kt、NetworkIdentityStore.kt 各加 stamp()）；测试：screenstate_test.go、screen_test.go、StampedCacheTests.kt）
#36｜云端备份：删除入口，恢复确认框里列出订阅名（r40）
#37｜首页代理卡片显示"现在通不通"（r43；网络变化后的可达性重测，息屏时推迟到亮屏补一次；测试：screen_test.go）
#38｜配置历史里标出"节点能连通"（r43；首页 fetch() 后只问一次激活配置，之后的事件刷新只看配置文件状态，不再每次进程间调用，见 ConfigVerified.kt、MainCustomRefresh.kt）
#39｜连接页写明"为什么直连 / 被拒绝"（r43）
#40｜构建产物名带版本号和时间（r43）
#41｜上游差异报告（手动，r43）
#42｜自动用最快的 IP（内核补丁 0003，r44）
#43｜测试其他 IP（配置检查页）：所有运营商的 IPv4 节点标识统一标红，目标网址 URL 标红；高亮逻辑独立于 IpTestView；修复 Spannable 类型引用的编译错误。
#44｜App 里的版本号带上 r 数字，关于页长版本号换行（r47）
#45｜测 IP：实测确认是不是 Cloudflare，入口运营商 / 登记国家自动查询（r48
#46｜内置文本编辑器：行号、YAML 高亮、撤销、查找替换、配置键补全（r49，r345 惰性读取补全行、按版本缓存名字表；花括号里的键上色、节点名使用独立颜色；测试：YamlHighlighterTests.kt；新增：EditorTokStyle.kt
#47｜配置卡片直达编辑入口
#48｜编辑器滑动卡顿的根治：整份文本着色一次，滑动时不再着色（r52）
#49｜编辑器惯性滚动：划一下松手后继续滑（r53
#50｜编辑器：大文件分段、缩进参考线、括号引号配对、问题标记、显示空白字符、订阅提示；长行续行缩进及逻辑行分隔线。新增：EditorGuideRenderer.kt、EditorWrapStyle.kt、EditorWrapRenderer.kt。测试：EditorWrapStyleTests.kt
#51｜编辑器保存即生效
#52｜测 IP 页面改成表格：直连测试首批 5 次全失败时提前停止，Sent 按实际握手次数统计
#53｜编辑器上下边距、配置卡片铅笔、双指缩放字号、键盘不打乱选中、运行中运行中的问题（并进错误与诊断页）（r59，r60 合并，r61 改成被动读取，r348 双指缩放…；订阅自动更新失败重试：第一次失败照常通知并按 2/5/15/30/60 分钟重试，最后一次固定落在失败后一个完整订阅间隔处（即原定的下一次更新；剩余放不下下一步就并入最后一次），任何间隔都不会比正常更新更晚或更勤，最多 6 次；间隔小于 15 分钟的订阅不重试，中间失败不通知，最后一次失败再通知；重试次数放在闹钟 Intent 的 extra 里，不存文件，重启或手动更新后从头算（UpdateRetry.kt、UpdateRetryPolicy.kt，测试：UpdateRetryPolicyTests.kt）
#54｜测 IP 表格：字号加 2、列铺满页面不再藏到屏外、长文字换行、机房名后加中文
#55｜编辑器普通文字换色、代理页卡片常显 IP、配置卡片铅笔居中、测 IP 表头灰底不再有缺口（r64）
#56｜编辑页：历史版本、保存和应用分开、历史逻辑修正
#57｜全 App 的 ✓ 和 ✗ 上色：✓ 绿、✗ 红，最粗最深（r69）
#58｜历史版本载入后不弹对比页：增、改、删直接标在编辑页里（r73）
#59｜编辑框能打中文：去掉"可见密码"输入类型（r76）
#60｜改注释也算修改：对比和编辑页的增改删标记把注释也比进去（r77）
#61｜编辑页的提示改成从上面弹出（r78）
#62｜测 IP 表（直连）加"登记国家""落地国家"，入口机房带国旗和中英文，入口运营商改名，速度列移到屏幕外（r79）
#63｜套入节点测补"入口机房""入口运营商""登记国家"（r80）
#64｜还原 LargeActionLabel.kt，让 CheckCustom 通过（r81）
#65｜修 r80 英文文案的撇号（r82）
#66｜套入节点测加"目标网址"：对你实际要用的网站测；目标网址模式中，落地国家和目标站机房紧接登记国家显示（r83）
#67｜目标站响应：读页面内容，认出页面自己的跳转和疑似地区限制（r84）
#68｜测 IP 加"延迟波动"和"耗时明细"两列（r85）
#69｜测其他 IP 的对话框加"读取配置的 IP"（r86）
#70｜编辑页历史版本标记与固定、顶栏整份文本复制
#71｜读取配置的 IP 改用代理页的逻辑、"填入"覆盖输入框、历史版本点选后关闭、编辑页三个点放大（r88）
#72｜测 IP：落地国家、入口运营商、登记国家全部实时查，不再用任何记忆
#73｜目标站响应的状态码后面加几个字的说明（r90）
#74｜编辑器页面与原版主题控件统一（r91）
#75｜IP 测速页面视觉统一（r92）
#76｜问题列表与错误诊断视觉统一（r93）
#77｜本地与云端备份对话框视觉统一（r94）
#78｜连接列表页视觉统一（r95）
#79｜修复备份表单读取输入内容的 Kotlin 编译错误（r96）
#80｜测 IP 行内按钮强调色跟随 App 主题（r97）
#81｜补齐编辑页主题控件适配（r98）
#82｜修复编辑页跳转行号输入框的 Kotlin 构造参数错误（r99）
#83｜测 IP“读取配置的 IP”按钮统一为 Material 主题样式（r100）
#84｜收紧配置卡片铅笔图标两侧间距（r101）
#85｜测 IP 总数和已测数量显示在测试模式标题行右侧
#86｜将测 IP 进度计数紧跟“实时状态”标题显示（r103）
#87｜保留最近一轮 IP 测试结果
#88｜已被 #89 取代：配置检查页按钮分组
#89｜配置检查页按钮重排（r105）
#90｜已被 #91、#93 取代：配置检查页说明与域名输入框
#91｜配置检查页说明按钮与域名输入框提示修正（r107）
#92｜将配置检查页说明按钮移入标题栏（r108）
#93｜修复配置检查页域名输入框缺少 Material AutoCompleteTextView 默认尺寸（r109）
#94｜配置检查页：表格行高、目标网址说明进弹窗、按钮列对齐（r110）
#95｜显示 IP 下载测速的原始错误及中文解释（r111）
#96｜下载测速失败原因显示在表格速度列（r112）
#97｜测速失败表格只显示 HTTP 状态码（r113）
#98｜直连与套入节点测速使用独立下载地址
#99｜测 IP 页面术语统一及下载测速从首字节计时
#100｜修复测 IP 英文字符串资源中的未转义撇号（r116）
#101｜配置检查页交互、ECH / DNS 真取消及推算配置文案（r117）
#102｜撤销 / 重做回到保存点时清除未保存状态（r118）
#103｜编辑配置时顶栏显示配置名（r119）
#104｜历史版本入口统一使用同一名称（r120）
#105｜非 config.yaml 文件的保存按钮标明会生效（r121）
#106｜将“正在用的配置”统一称为“已应用的版本”（r122）
#107｜撤销 / 重做图标对齐 App 顶栏样式（r123）
#108｜split 模式应用按钮按已应用版本状态变淡（r124）
#109｜历史版本长按菜单支持删除（r125）
#109a｜修正历史版本删除时的列表集合（r126）
#110｜历史版本内容比较增加 SHA-256 缓存（r127）
#111｜历史列表行数与增删行统计缓存（r128）
#112｜查找与替换支持正则表达式（r129）
#113｜编辑器跳到定义（r130）
#114｜核对编辑器临时配置检查是否读取配置目录文件（r131）
#115｜补齐历史版本哈希与 .stat 缓存实现（r132） （本号下有 2 段，同一文件）
#116｜统一已应用版本文案及应用成功提示（r134）
#117｜调整撤销重做点击盒并修正历史删除行映射（r135）
#118｜将编辑器查找与替换统一到 TextSearch（r136，r346 查找输入防抖与关闭清理）
#119｜修正正则偏好键与错误提示（r137）
#120｜跳到定义改为按光标所在行解析引用（r138）
#121｜收紧历史版本哈希缓存并规范 .stat 文件格式（r139）
#122｜修正 YAML 跳转引用类型与正则零宽匹配边界（r140）
#123｜补齐编辑器正则与定义跳转边界处理（r141）
#124｜补齐历史版本提示与对比图例文案（r142）
#125｜确认 split 检查临时目录与实际应用的 Provider 路径行为一致（r143）
#126｜修正正则替换零宽推进与 UI 文本读取线程（r144）
#127｜已应用版本分支直接更新 split 按钮状态（r145）
#128｜对齐编辑器任务登记与实际提交（r146）
#129｜清理普通文本全部替换的不可达分支（r147）
#130｜移除未使用的应用状态比较请求（r148）
#131｜精确修正文案分隔符（r149）
#132｜补充缓存收益范围与应用按钮状态局限（r150）
#133｜修复历史版本比较的哈希参数类型错误（r151）
#134｜修复跳到定义和历史列表的两处 Kotlin 编译错误（r152）
#135｜修正编辑器右上角更多按钮的图标对比度（r153）
#136｜调整编辑页历史保存按钮文案（r154）
#137｜更换编辑页撤销 / 重做图标并匹配查找文字大小（r155）
#138｜修正运行中的问题与错误页说明文案（r161）
#139｜将运行中的问题纳入诊断包（r162）
#140｜节点地址问题增加失败门槛和断网排除（r163）
#141｜节点测速成功后恢复对应的地址问题（r164）
#142｜读取问题列表时惰性恢复长期未复现的问题（r165）
#143｜清除节点超时记录时保存测速批次时间（r166）
#144｜为运行中的问题添加页面内处理提示（r167）
#145｜统一首页问题与节点连通文案（补充五 41–43）
#146｜首页和通知栏区分读取失败（补充五 44–45）
#147｜首页连通状态显示失败原因与结果时间，并限制历史标记（补充五 46–47）
#148｜删除已废弃的空网络状态文件（补充五 48）
#149｜勾叉后绘制固定颜色实心圆点（r170，补充六提交 1）
#150｜配置历史勾叉接入及端口列宽适配（r170，补充六提交 2）
#151｜代理页在用 IP 实心圆点（r171，补充六提交 4）
#152｜全局圆点颜色统一为固定绿红两色（r173，补充六颜色修订及 Int 类型修正）
#153｜勾叉后圆点放大、满饱和、像素对齐（r174）
#154｜勾叉改为“实心圆 + 白色勾 / 叉”的图标（r175）
#155｜勾叉图标缩小到字号的 0.6 倍（r176）
#156｜已保存 IP：筛选 / 展开持久化；按数据版本刷新、Store 解析缓存；首次异步读、来源局刷、批删撤销、测速请…；直连速度开关、运营商标题、来源胶囊等显示细节见 docs/v2/details/156.md；测试：SavedIpSortVisibilityTests.kt
#157｜文档规范：建立 docs/v2 三文档，冻结旧文档并增加检查。
#158｜已保存 IP 独立直连 / 经节点下载测速
#159｜已保存 IP 按运营商独立保存双测速列排序：直连 / 经节点表头分别按各自速度值排序
#160｜已保存 IP 表头按列多选筛选与自选显示列：稳定列名状态、隐藏列同步宽度 / 表头 / 单元格
#161｜配置检查页测 IP 表头和下载按钮固定分行，按文字实测宽度保护列宽（r301）
#162｜测 IP 结果表与已保存 IP 共用同一张表，保存完整结果快照
#163｜已保存 IP 新增上限 300，单运营商展开，整表横向滚动
#164｜已保存页搜索匹配 IP 及表格八个可筛选列的显示文字
#165｜表格横向滚动恢复：缓存 liveTableScrollX，同帧多次刷新合并为一次重建；新表布局完成后用一次性 OnLayoutChangeListener 恢复滚动位置
#166｜测 IP 表与已保存 IP 表按综合指标标出前三名推荐 IP（橙色“推荐”标签
#167｜配置检查页测 IP 表移除精简 / 完整显示列切换，始终显示完整列
#168｜网络运营商识别：移动卡优先 MCC/MNC；其他网络绑定底层网络，并发查 IPIP/PConline，无共识再查 Bilibili；总超时，至少两接口一致才采信。跨进程保存三接口明细；设置页自定义运营商下 14sp 展示，首页仅显示总结果。识别缓存键不含 IPv6、测速签名含 IPv6；链路回调仅响应当前网络。测试：CarrierOperatorConsensusTests.kt
#169｜按运营商自动切换节点：识别、配置载入 / 恢复、设置保存、开关开启时按当前运营商套用；默认开启的全局开关跨进程持久化；任务串行校验网络签名。手动换节点 / 载入清旧记录；目标已选中跳过重复切换 / 写入；空组 / 空节点跳过；已识别但未配置的固定运营商提示但不计错。支持电信、联通、移动、广电映射及自定义关键词；映射页按需加载所选组节点。运行前查核心组并按当前选中节点判断是否切换；目标组 / 节点不存在时首页和诊断页提示并计问题，映射页标红「已不存在」；首页提示首个冒号前标红。测试：CarrierSwitchMatcherTests.kt、CarrierSwitchTargetCheckTests.kt。
#170｜订阅更新后显示变更摘要：仅保留非 File 订阅上一份 config.yaml，打开错误与诊断页时按需比较并显示新增 / 删除行数
#171｜纯逻辑 JVM 测试：YamlLint、YamlPairs、TextSearch、恢复映射策略、开关策略、运营商关键词匹配（含无效映射跳过及后续有效规则）；Kotlin 2.1.0 直接编译运行，独立于 Gradle / Build Debug。测试：YamlLintTests.kt、YamlPairsTests.kt、TextSearchTests.kt、RestoreCarrierSwitchTests.kt、CarrierSwitchMatcherTests.kt
#172｜编辑器重命名：按 YAML 结构同步代理组 / 节点定义及 proxy / policy 引用；应用成功后更新运营商映射。renamedName、decodeYamlDoubleQuoted 拆至 EditorRenameNames.kt。测试：YamlRenameTests.kt、CarrierSwitchRenameTests.kt
#173｜订阅更新后节点数骤降提醒：更新前至少 10 个节点且更新后不超过一半时，在首页和错误诊断页提示并可忽略。测试：ConfigProxyCountTests.kt
#174｜首页“运行中”后显示已运行时间（如“运行中 · 1小时23分”，满一天为“2天1小时23分”，不足一分钟显示“0分”）：服务启动时在 :background 进程记录 elapsedRealtime（StatusProvider 三处挂钩），首页只在 fetch() 时读一次，复用已有 1 秒 ticker（仅运行且在前台）每分钟重建一次文字；配置重载不清零，真正停止再启动才清零。测试：UptimeFormatTests.kt
#175｜拆分已保存 IP 页及配置检查长函数：IpTestView、IpTestDialog.ask、SavedIpDesign、批量保存对话框拆为独立组件；新增函数长度检查（scripts/check-function-length.py、scripts/size-limits.txt）；Kotlin daemon 仅保留 `-Xmx3g`。拆分出的文件清单见 docs/v2/details/175.md。
#176｜通知栏拆分为独立流量行与 IP 行：原“显示流量”开关控制实时速度与累计流量，新增默认开启的“显示 IP”开关并按内核事件更新；收起通知时将实时速度与 IP/节点合并显示在同一正文行，展开时分行显示；仅流量开启时亮屏每 5 秒刷新、息屏暂停，旧备份缺少 showIp 时恢复为开启。测试：NotificationDisplayPolicyTests.kt
#177｜编辑器问题一键修复：后台计算 Tab、缩进、引用名候选，逐项经 YamlLint 验证；应用前后核对全文，整段替换为单次撤销。逻辑拆为 YamlFix.kt、YamlFixIndent.kt、YamlFixName.kt；UI 拆为 EditorProblemsDialog.kt、EditorFixDialog.kt、EditorFixController.kt，EditorDesign.kt 仅转发。测试：YamlFixTests.kt。
#178｜IPv6 地址显示与测试：代理卡片按 `ip-version` 选地址族，IPv6 独立最多显示 4 个且不测速；域名并发查 A / AAAA，共用 10 秒总超时，IPv4 / IPv6 分别最多 8 / 4 个并过滤 fake-ip；无 IPv6 网络时仅直连测试跳过 IPv6。测试：display_v6_test.go、iptest_config_test.go、iptest_resolve_test.go、IpTextFitTests.kt、IpTestIpv6Tests.kt；Go 测试未纳入 CI。
#179｜配置列表在文件/URL旁显示 config.yaml 大小，间距 14dp、两位小数，按 1024 进位；仅读取 pending/imported 对应文件，不扫描目录、不请求网络。
#180｜国家 IP 自动应用：按 Hosts/Server 解析候选、规划并写入目标配置；目标选择、页面、历史及节点自愈见 `docs/v2/details/180.md`。端口模式按共用端口规划，失败按 IP+端口排除；自动/手动轮换、备用国家、预览和首页结果按详情执行。解析缓存：节点指纹（名称/server/端口/顺序）变化或缓存满 12 小时作废；失败域名退避 5/15/60 分钟，成功、事件及网络变化清除；无网络不请求核心，恢复后补应用；自动分批解析、切节点 2 秒合并末次事件。节点连通检查 `reachCheck` 默认关闭；成功结果不跨运行缓存，失败缓存 5 分钟，网络变化或手动应用清除。lastAppliedAt 仅实际写入成功时更新；每次自动/手动应用均记录结果（IP 变化、无变化、跳过、失败），逐条显示；订阅更新失败含静默重试也记录；首页状态卡、国家中文名和 hosts 键选择见详情；历史入口统一显示“历史记录”。测试：ProxyIpBackupTests、ProxyIpSelectionTests、ProxyIpPortPlanTests、ProxyIpSourceRecordPolicyTests、ProxyIpRerunMarkTests、ProxyIpResultTextTests、ProxyIpResolveGuardTests、ProxyIpSourcePlanTests、ProxyIpTextRewriteTests、ProxyServerScannerTests、ProxyHostsKeyScannerTests、ProxyIpSourceAutoTargetTests、ProxyIpSourceRenameTests、ProxyIpResolveCacheTests、ProxyIpScanCacheTests、ProxyIpSelectionGateTests、ProxyIpPreResolveTests、ProxyIpSourcePlannerTests、ProxyIpStagedResolveTests、ProxyIpManualHandoffTests、ProxyIpSourceTargetFollowTests、ProxyIpHistoryTests.kt、ProxyIpResolveKeepTests.kt、ProxyIpSelectionWorkerTests.kt、ProxyIpReachLoopTests、ProxyIpCountryTextTests、ProxyIpSelectionHealTests。 备用国家：服务器模式的“当前写入”和首页卡片标出走备用的节点（lastBackupNodes）；备用国家被订阅更新掉时按钮标“订阅中已无”、运行结果写明；选国家弹窗“未解析，N 个域名”并带“解析域名”按钮（只在点按时解析，结果进同一份解析缓存，ProxyIpCountsResolver.kt）。实现文件：ProxyIpCountryText.kt、ProxyIpHistory.kt、ProxyIpHomeState.kt、ProxyIpHistoryDialog.kt、ProxyIpHistoryStyle.kt、ProxyIpHistoryViews.kt、ProxyIpHostsNodeRows.kt、ProxyIpStatusCard.kt。
#181｜访问控制应用列表加入分身（双开、工作资料）应用：显示“(分身)”后缀，选择键为“包名:使用者ID”（本空间仍是原包名），交给 VpnService 前还原成包名；应用列表缓存补进分身 uid，PROCESS-NAME 规则对分身生效。枚举优先隐藏接口 getInstalledPackagesAsUser（需 adb 授予 INTERACT_ACROSS_USERS），不可用时回退 LauncherApps；只在打开列表和包变化时查询，不轮询、不缓存。实现文件：CloneApps.kt、CloneAppKey.kt、CrossUser.kt。测试：CloneAppKeyTests.kt。
