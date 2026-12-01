# 车型参数库（DriveDeck 数据接入）

## 数据从哪来

`docs/` 下的四份产物来自 DriveDeck（`com.ovz.russcanner` 2.1.50）的 obd/v2 目录：

| 文件 | 规模 |
|---|---|
| `drivedeck-brands.json` | 177 品牌 |
| `drivedeck-profiles.csv` | 2,089 行品牌↔配置绑定 / 1,304 个配置 |
| `drivedeck-pids.csv` | 124,018 条 PID 全字段 |
| `drivedeck-pid-lib.json` | 655 组、33.8 MB |

APK 里装的是压缩后的子集，由 `tools/build_dd_assets.py` 生成：

```
assets/dd/index.json        品牌 → 车型 → 组号（95 KB）
assets/dd/g/<组号>.json.gz  组内 PID（655 个文件，合计 2.0 MB）
```

字段在 JSON 里是定长数组，省掉键名：

```
[cmd, hdr, tp, dl, mul, div, ofs, bit, sbi, un, nm, snm]
```

APK 从 0.9 MB 涨到 2.3 MB。

## App 里怎么用

1. 车辆 → 品牌（点一下，177 个品牌，可搜关键字）
2. 车辆 → 车型（该品牌下的配置，副标题是描述 + 组数）
3. 车辆参数库 →「浏览 / 挑选参数」→ 多选（带搜索）→ 保存

保存后：

- `PidTable` 把选中的项接进数据表，分组记为「车型」（第 8 组）
- 主界面卡片列表末尾会多出这些项（`Prefs.order()` 把新 key 追加到末尾）
- 文件存 `files/dd_selected.json`，下次启动由 `App.onCreate → PidTable.init` 读回
- 「清空」删掉文件和内存里的项，主界面卡片跟着消失

## 解码

DriveDeck 的公式是线性的：`value = raw * mul / div + ofs`，`raw` 取 `dl` 个字节（大端）。
`bit > 1` 时先按 `(raw >> sbi) & ((1<<bit)-1)` 截位域。

`Pid.K_LINEAR` 对应这条公式。`Pid.fromDd()` 负责：

- 命令首字节是服务号，应答前缀 = 服务号 + 0x40（`010C → 410C`、`21D9 → 61D9`、`2211A1 → 6211A1`）
- 2 位命令（只有 PID）补 `01`
- 单位按 `UN` 枚举查表，认不出来的留空，不瞎猜
- 短名去掉 `[ECM]` 这类模块标记和尾部括号说明，放不下由 TextView 省略

## 轮询

`Elm327Client` 的改动：

- `discover()` 结束时把用户装的项直接并入轮询列表（不等支持位图）
- 每项带 `canHeader`（`7E0` / `7E1` / `8210F1`）时先发 `ATSH<id>`，回到默认项时发 `ATSH7DF`
- 连续 3 轮无应答自动移出轮询，日志里记「N 项无应答，已移出轮询」

## 局限

- `BIT / SBI` 的语义是从样本反推的，`bit<=1` 按整段字节解码，`bit>1` 按位域。少数项可能偏
- `UN` 只认常见的那批（温度 / 压力 / 电压 / 电流 / 转速 / 车速 / 里程 / % / L / L/h / Nm / s / ms / g/s）
- 29 位 CAN 头（6 位 hex）直接丢给 `ATSH`，部分适配器需要 8 位完整格式，遇到读不到再补
- 同一配置里几十上百项是常态，界面上按命令去重，同名不同命令的会都留着
