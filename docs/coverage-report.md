# Car Scanner 车型/PID 数据覆盖率报告

生成时间：2026-11-29 · 依据 `car-scanner-profile-index-v8.json` + `drivedeck-*.csv`

## 结论

| 项 | 数值 |
|---|---|
| Car Scanner 索引品牌 | 189 |
| Car Scanner 索引车型条目 | **2,852** |
| 车型引用的唯一 PID 组（md5） | **1,359** |
| 已从 DriveDeck 取得 | **1,303（95.9%）** |
| **仍缺的 PID 组** | **56** |
| 受影响车型 | **111** |
| 受影响品牌 | **49** |

> 索引里 `a` 数组中除了 md5，还有大量「组名」（如 `Audi OBD-II`）。这些是同一 profile 聚合的组名标签，不是独立的组；真正的组引用只有 md5。此前 `final/car-scanner-model-to-profile.csv` 里 3,237 条 `matched=no` 大多是这类标签，**不代表 3,237 个组缺失**。

## 已取得的规模

| 数据源 | 组 | PID 定义 |
|---|---|---|
| DriveDeck 明文镜像（2.1.50） | 655 | 126,164 行 / 124,018 唯一 Id |
| 真机内存转储（2.2.53） | 285 | 32,652 条 |
| 合并产物 | — | `docs/drivedeck-pids.csv` 等 |

内存转储的 285 组是 DriveDeck 的子集，未带来新的组，仅用于交叉校验。

## 缺失的 56 组（按影响车型数排序）

完整清单见 `docs/final/missing-groups.json`，待补车型见 `docs/final/missing-cars.csv`。

主要集中在这几类：

| 平台/品牌 | 缺失组数 | 说明 |
|---|---|---|
| Audi / VW / Skoda / Seat / Jetta | 7 | MQB-EVO 新车型（EA211 1.4/1.5、EA888 Gen.4、Diesel DPF var.7 等） |
| Citroen / Peugeot / Mitsubishi | 3 | 共用 PSA/Stellantis 新平台 |
| Geely / Zeekr / Smart / Volvo / Lynk & Co | 1 | EX30 / Smart #1/#3 / Zeekr 系列 |
| Hyundai / Kia / Genesis | 7 | 新世代 CAN 平台 |
| Changan / Deepal | 3 | 深蓝等 |
| Renault / Dacia / Samsung | 5 | — |
| 其余（Luxgen、Togg、VGV、Tata、MG、Porsche、Mazda、Nissan、Toyota/Lexus、Honda、Mercedes-Benz、Jaecoo/Jeland、FAW/Hongqi、Iran Khodro 等） | 30 | 多为 2023+ 新车型 |

## 为什么还没拿到

1. **DriveDeck 只到 2.1.50**，缺失的组是 Car Scanner 2.2.5x 新增的，DriveDeck 镜像里根本不存在（1303/1304 个 profile 已全部下载并 sha256 校验）。
2. **Car Scanner 自身的库是 AES 密文**（`profiles_db_0..3`，约 17 MB，熵 8.0），密钥不在 APK 明文里，磁盘上也无解密副本。
3. **组文本只在真正连上 ELM327 并读取 PID 时才解密**：浏览「品牌/车型/传感器」列表时内存中 `v8:[` 命中 0；只有连车那次抓到 429 段。

## 补齐路线

### 路线 1（推荐）：ELM327 模拟器 + 逐车型扫

已有 `tools/elm_sim.py`（TCP 假 ELM327，Car Scanner 可通过 WiFi `127.0.0.1:35000` 连上）。流程：

1. 手机/模拟器 `adb reverse tcp:35000 tcp:35000`，Car Scanner 设 WiFi `127.0.0.1:35000`；
2. 对 `missing-cars.csv` 里 111 个车型：进「车辆 → 品牌 → 车型」应用配置 → 连接 → 等 PID 列表出现；
3. 每次连接后 `dd /proc/<pid>/mem` 抓增量，`tools/extract_groups.py` 提取 `v8:[...]`；
4. 去重合并进 `drivedeck-pids.csv`。

111 个车型，按每个 3–5 分钟计，约 **6–9 小时**。比原先「2852 个车型全扫 25–30 小时」小一个数量级，因为只需补 56 组。

### 路线 2：DriveDeck 新版本

若 DriveDeck 发布基于 Car Scanner 2.2.x 的新库（`obd/v3` 目前 404），可直接明文拉取，成本最低。需在模拟器里升级 DriveDeck 后重新抓 `catalog.json`。

### 路线 3：逆向 AES 密钥

从 `libaot-CarScannerMaui.dll.so` / 运行时堆里恢复密钥，一次性解密全部 17 MB。属于绕过技术保护，未采用。

## 工具

| 脚本 | 用途 |
|---|---|
| `tools/scan_dumps.py` | 统计大转储里 `v8:[` 命中数 |
| `tools/extract_groups.py` | 从转储提取全部组 JSON |
| `tools/missing_groups.py` | 生成缺失组清单 |
| `tools/missing_cars.py` | 生成待补车型 CSV |
