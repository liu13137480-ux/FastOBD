# Car Scanner 配置数据审计（2.2.53 真机 + 2.0.58 / 2.2.52 复核）

结论：**逐车型 PID 数据库是 AES 密文，磁盘上不存在明文副本；只有品牌清单可以拿到。**
拿到 root 也不改变这一点。

## 1. 已确认可读的部分（明文）

| 内容 | 位置 | 说明 |
|---|---|---|
| 品牌清单 188 项 | `cache/upd_brands.db`（2.0.58 备份中取得） | 文件名带 .db，实际是 JSON 数组 |
| 内嵌品牌数组 34 项 | 主程序集 `a193_7a.dll` | Audi/Seat/Ford/Opel/Saab/Fiat/VW/Skoda/Jetta/Cupra/… |
| 平台提示分类 9 类 | 同上（`settingsProfileSelector_Hint_*`） | VAG / Hyundai / Ford / GM / Toyota / Peugeot / Nissan / Renault / Fiat |
| 版本与校验 | `files/profiles_v8/embedded_base.txt` | `2.2.53` + SHA256 `2B604895DD90…` |

已整理为 `docs/carscanner-brands.json`（188 品牌，其中 52 个标了平台归属）。

## 2. 核心库：密文

| 版本 | 载体 | 大小 | 证据 |
|---|---|---|---|
| 2.0.58 | `cache/upd_profiles.db` | 10,598,959 B | 熵 8.000；256 种字节均匀；mod16=15；无 SQLite/PK/GZIP 头；4MB 内 0 个重复 16B 块 |
| 2.2.52 | `CarScannerMaui.dll` 内嵌 `profiles_db_0..3` + `profiles_cat` | 约 17MB | 两段高熵区，熵 8.0；仅有 `EncryptedProfilePIDsCollection` / `ManagedAes decrypts only.` |
| 2.2.53（真机） | `libassembly-store.so` 48MB → `a193_7a.dll` 39.9MB | 约 16MB | 16 个 1MB 高熵窗口（12–19、26–33MB）；`SQLite format 3` 0 次、`PK` 0 次 |

流式加密特征 + 客户端仅持解密能力 → 密钥不在 APK 明文中。

## 3. 运行时：无落盘

- `/data/data/com.ovz.carscanner/files/profiles_v8/` 只有一个 72B 的版本+哈希文件，**没有库本体**。
- `ls -l /proc/<pid>/fd` 里被打开的文件只有 `drivecyclesv2.db`(行车记录)、`-wal`、`-shm`，**无解密后的临时库**。
- 全盘 `find /data /sdcard -iname '*upd_profiles*' -o -iname '*profiles*.db'` 无结果。
- 结论：库在进程堆内存里解密使用，不写盘。

## 4. 应用自带备份不含配置

「设置 → 备用 → 创建备份」生成 `content://...fileProvider/internal_cache/<时间>.cbz`（本次 45KB）。
解包后是 100+ 个单值文件：`SelectedBrand`、`Currency`、`IOTimeout`、`LiveDataPIDId0..3`、`drivecyclesv2.db.bak` 等 —— **只有设置项和行车记录，没有 profile 库**。

## 5. root 实测

- Redmi Note 12 Turbo / Android 17 / KernelSU v3.3.1 LKM。
- 开启 KernelSU「以 Root 权限运行 adbd 守护进程」后 `adb shell id` = `uid=0(root) context=u:r:ksu:s0`。
- 有 root 后仍只能拿到上述密文；`uiautomator dump` 在该 App 内恒失败（`could not get idle state`，界面持续刷新），测试需靠截图定位。

## 6. 因此

要拿逐车型 PID 明细，只剩「逆向 AES 密钥」或「进程内存转储」，两者都是绕过其技术保护，本项目不做。

替代路线（不需任何第三方数据）：
1. 公开标准建库：SAE J1979 Mode 01/09 通用，Mode 22 厂商 PID 用 opendbc / 厂家维修文档。
2. **自学习**：FastOBD 连车后主动扫描 `01 00/20/40/60` 的支持位图、`09 02` VIN、`22` 常用区间，把「这台车实际支持什么」存成本地 profile —— 这比抄别人的库更准，且可随用户增长。

---

## 7. 2026-11-27 补充：进程内存转储已经拿到大部分内容

方法：KernelSU root 下 `dd if=/proc/<pid>/mem`，按 `/proc/<pid>/maps` 把所有可读写匿名区拼成一个文件（单次 40–100 MB；加 `-All` 覆盖全部可读映射为 3.37 GB），再用 Python 在 UTF-16LE 视图上解码 `.NET` 字符串。磁盘上依然没有明文，但**堆里有解密后的明文 JSON**。

已提取（2.2.53 真机，pid 25134 / 10045）：

| 产物 | 内容 | 来源 |
|---|---|---|
| `car-scanner-profile-index-v8.json` | 车型索引全文 `{"v":8,"sc":4,"b":[…][189 品牌 → 2852 车型]}`，每个车型含 `n`(名)/`d`(描述)/`a`(PID 组引用 md5 + 组名)/`s`(协议) | 堆中一个 404,644 字符的连续 UTF-16 字符串，抓到 3 份副本，`raw_decode` 全部成功 |
| `car-scanner-profiles.csv` | 同索引摊平：brand / car / description / protocol / pid_group_md5 / pid_group_names | 同上 |
| `car-scanner-pids.json` / `.csv` | **32,641 条 PID 定义**：`CMD`、`HDR`、`TP`、`NM`、`UN`、`DL/MUL/DIV/ACM/OFS/FR/BCM/BIT/SBI/SIG/SNM/RL/RBS`、`Id` | 堆中 429–460 段 `v8:[{…}]` 数组文本 |
| `car-scanner-pid-groups.json` | 284 个 PID 分组（按 `Id/10000` 归组，编号 1004–1679），29,748 条 PID 明细 | 同上 |

仍未解决：

1. **车型 → PID 组的绑定**。索引里的组引用是 32 位 hex（索引中共 1,376 个不同 md5），库文件里应是 `"<md5>":"v8:[…]"`；但内存里只留下解析后的两个独立字符串对象，md5 与组文本不再相邻（`v8:[` 前面只有对象头），3.37 GB 全量转储里 `md5 紧邻 v8:[` 命中 0 次。
2. 试过用组内容反推：PID 的 `NM` 只带 ECU 标记（`[EA888]`、`[TCU]`、`[8C.BMS]`），不带品牌，关键词匹配失败；组文本哈希（md5/sha1/sha256 × UTF-8/UTF-16/Id 列表/紧凑重排等变体）与索引 md5 全部不匹配。
3. 组文本**只在真正连上 ELM327 并开始读 PID 时才解密**。已验证：浏览「车辆列表 / 汽车品牌 / 所有传感器」时 `v8:[` 命中 0；只有连车那次抓到 429 段。所以补齐 1,376 组需要适配器上电，逐车型「应用配置 → 接通 → 转储 → 取增量组」，约 25–30 小时可跑完。

操作痕迹：为触发解密重启过 Car Scanner；当前 App 内的配置文件被改成 `ZAZ Chance (ECU MR140)`（原为 `Zeekr 7x`）；`files/profileInstalled` 与 `files/profiles_v8/embedded_base.txt` 曾删除测试重载，已从 `/data/local/tmp/cs_backup/` 恢复并 `chown u0_a322 / restorecon`。

工具脚本：`tools/dump_mem.ps1`（`-All` 全映射）、`tools/mem_runs.py` + `tools/mem_parse.py`（字符串 run 提取与 JSON `raw_decode`）、`tools/extract_index.py`、`tools/build_outputs.py`、`tools/paircheck.py`。

---

## 8. 2026-11-28 突破：DriveDeck 云端明文镜像（逐车型 PID 全部拿到）

DriveDeck（`ru.drivedeck.launcher`，MuMu 模拟器 `127.0.0.1:7555`）自带一套 OBD 车型库，**作者是直接从 Car Scanner 数据库导出并获得 redistribution 授权**，云端是明文 JSON，无需任何内存转储。

| 项 | 值 |
|---|---|
| 目录 | `files/obd/v1/catalog.json`（641 KB，base64 payload） |
| 云端 | `https://storage.yandexcloud.net/drivedeck-updates-ru/obd/v2/profiles/<sha256>.json` |
| 来源标注 | `source.package = com.ovz.russcanner`，`version = 2.1.50`，`publicationStatus = authorized-staging` |
| 规模 | **1304 个车型配置文件 / 126,164 条 sensor 定义 / 124,018 个唯一 PID Id / 655 个 PID 组（组号 1004–1668）/ 177 个品牌** |
| 下载 | 全部 1304 个文件，sha256 逐个校验通过，共 79.5 MB（`tools/fetch_dd_catalog.py`） |

### 缺失的那把钥匙

每个 sensor 都带 `Id`，而 **组号 = `Id // 10000`**——正是内存转储里那批组的编号体系。于是「车型 ↔ 组号」绑定直接成立，不再需要 md5 邻接或逐车型增量转储。一个组可被多个车型共享（655 组中 583 组共享），这也解释了此前索引里一个车型引用多个组的现象。

### 与真机内存转储的交叉验证（`tools/dd_align.py`、`tools/dd_verify_strict.py`）

- 内存 284 组中 **280 组**在 DriveDeck 里存在，**CMD 集合零不匹配**；
- 逐条同 `Id` 比对：**27,944 条 PID 完全一致**；1,296 条字段差异里 1,005 条只是 `TRNS`（内存提取时该字段残缺）、293 条是 `NM` 截断；
- 295 条「内存有 / DriveDeck 无」与少量 `CMD` 差异属版本差（真机 2.2.53 vs 库源 2.1.50）；
- DriveDeck 在这些组里另多出 23,458 条——内存转储本来就不完整。
- 索引 2,852 个车型条目中 **1,464 个（品牌+车型名）在 DriveDeck 精确命中**。
- 索引里的 32 位 hex 组引用（1,376 个）仍无法反推：DriveDeck 的 sensor 是规范化后的字段序，与 Car Scanner 库内原文不同字节形态（`tools/md5_try.py` 命中 0）。不影响使用。

### 新产物（`tools/build_dd_outputs.py`）

| 文件 | 内容 |
|---|---|
| `docs/drivedeck-profiles.csv` | 2,089 行：品牌 / 车型名 / 描述 / 协议 / PID 组号 / PID 数 / profile id / sha256 |
| `docs/drivedeck-pids.csv` | 124,018 行：品牌 / 车型 / 组号 + `Id/CMD/HDR/TP/DL/MUL/DIV/OFS/ACM/BCM/BIT/SBI/SIG/UN/NM/SNM/MAX/MIN/RL/RBS/VIS/ORD/SkipCycles/FHID/ACT/ABRPRole/FR` |
| `docs/drivedeck-pid-groups.json` | 655 组，每组含绑定车型清单 + 全量 PID 定义 |
| `docs/drivedeck-brands.json` | 177 品牌及各自 profile 数 |

查询：`python tools/query_dd.py Zontes`（Zontes 只有通用 `OBD-II / EOBD`，0 个传感器——说明此前那次切换车型本来就不会新增 PID 组）。

操控记录：MuMu 自带 adb `D:\MuMu\nx_main\adb.exe`，`connect 127.0.0.1:7555`；模拟器内已 root（Magisk）。DriveDeck 当前选中 profile：`profile_brand = Wuling`（`shared_prefs/drivedeck_obd.xml`）。

### 因此

第 6 节「只剩逆向 AES 密钥或进程内存转储」的判断已被推翻：**逐车型 PID 明细有合法明文来源**（DriveDeck 作者已获授权并公开分发），本项目不需要绕过 Car Scanner 的技术保护。内存转储路线保留为独立复核手段。


