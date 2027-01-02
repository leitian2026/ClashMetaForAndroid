# Backup inventory — CUSTOM #17
每项持久化数据默认备份。仅允许排除可重新下载（注明来源）、账号密码、备份文件自身。
| 键 | 持久化位置/来源 | 策略 |
|---|---|---|
| prefs:ui | App SharedPreferences ui，manifest 中保存（排除 hide_app_icon） | 备份 |
| prefs:service | service SharedPreferences；排除 active_profile UUID | 备份 |
| prefs:custom_config_check | SharedPreferences custom_config_check | 备份 |
| prefs:custom_saved_ip_ui | SharedPreferences custom_saved_ip_ui | 备份 |
| prefs:custom_editor | SharedPreferences custom_editor | 备份 |
| prefs:custom_errors | SharedPreferences custom_errors | 备份 |
| prefs:custom_ip_source | SharedPreferences custom_ip_source（国家 IP 应用总开关；只由 :background 读写，导出/恢复经 StatusProvider 桥，不在 App 进程直接读写） | 备份 |
| prefs:app | SharedPreferences app | 备份 |
| prefs:tips | SharedPreferences tips | 备份 |
| room:imported | profiles Room Imported metadata; profile configs handled by legacy backup | 备份 |
| room:pending | profiles Room Pending metadata | 备份 |
| room:selections | profiles Room Selection | 备份 |
| dir:pending | filesDir/pending pending files | 备份 |
| dir:processing | processingDir | 备份 |
| dir:custom/pinned_nodes | filesDir/custom/pinned_nodes/<uuid>.json 固定节点（类型、server、端口）；恢复时按订阅 UUID 改名 | 备份 |
| file:custom/ip_history.json | filesDir/custom/ip_history.json | 备份 |
| dir:custom/update_guard | filesDir/custom/update_guard | 备份 |
| dir:custom_backups | filesDir/custom_backups pre-restore safety ZIP archives | 不备份：备份文件自身 |
| dir:custom/config_update_snapshot | filesDir/custom/config_update_snapshot/$uuid.yaml | 备份 |
| dir:custom/crash | filesDir/custom/crash | 备份 |
| dir:custom/config_history | filesDir/custom/config_history incl. markers and pinned configs | 备份 |
| file:custom_network_identity.json | filesDir custom network identity | 备份 |
| file:custom_carrier_switch_*.json | filesDir per-profile carrier mappings | 备份 |
| file:custom_ip_source_*.json | filesDir per-target-profile subscription country IP rules, including applyPort, original hosts entries, explicit target-node country overrides, pool signatures, pending rerun marker, pending port move (port and since), reachCheck switch, backup countries and the nodes standing on a backup (lastBackupNodes), write history, and the user's explicit target-save timestamp (targetSelectedAt; not changed by later history writes); source/target UUIDs remapped on restore | 备份 |
| file:logs/clash-*.log | Clash logs | 备份 |
| prefs:custom_cloud_backup | CloudBackup account/app_password/backup_password，密码凭据 | 不备份：账号密码 |
| file:backup/archive | generated backup archives | 不备份：备份文件自身 |
| prefs:custom_saved_ips | SharedPreferences custom_saved_ips（已保存的 IP；导出为 manifest 的 savedIps） | 备份 |
| prefs:custom_geosite | SharedPreferences custom_geosite（只导出下载地址 geoUrls） | 备份 |
| dir:imported | filesDir/imported 订阅配置文件；导出为 ZIP 内 profiles/<uuid>/，恢复时写入 pending | 备份 |
| dir:clash | filesDir/clash 内核 home（geo 数据库、provider 缓存、cache.db；含 #185 自动组当前节点（含点选）和整组测速顺序，可由测速重新得出）；来源：订阅与 geo 下载地址；override.json 由 manifest 的 override 另行导出 | 不备份：可重新下载，来源注明 |
| dir:custom/geo | filesDir/custom/geo 地理库保留副本；来源：geo 下载地址（geoUrls 已备份） | 不备份：可重新下载，来源注明 |
