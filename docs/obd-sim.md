# 电脑端 OBD-II / ELM327 模拟器

`tools/obd_sim.py` —— 在 PC 上模拟一个 ELM327 WiFi 适配器，手机上的 Car Scanner / Torque /
FastOBD 连上来就能读实时数据、VIN、故障码。用来做 App 联调，不需要真车、不需要上电。

## 启动

```bat
tools\run_sim.bat
```

或手动：

```bash
python tools/obd_sim.py --port 35000 --vin LSVAU2180N2123456 --dtc P0300,P0420
```

常用参数：

| 参数 | 说明 |
|---|---|
| `--port 35000` | 监听端口（默认 35000） |
| `--vin <17位>` | 09 02 返回的 VIN，同时也是 22 F1 90 的返回值 |
| `--dtc P0300,P0420` | 初始故障码，`04` 清码后变空 |
| `--scenario drive\|idle` | 行驶循环 / 原地怠速 |
| `--speed 3` | 时间倍速，3 = 120 秒循环压缩成 40 秒，方便看曲线 |
| `--fuel 62` | 油量百分比 |
| `--trace` / `--quiet` | 是否把每条命令打到控制台（默认打） |
| `--log` | 会话日志，默认 `tools/obd_sim.log` |

## 手机怎么连

### 方案 A：USB + adb reverse（推荐，绕开一切网络问题）

```bat
tools\connect_phone.bat
```

然后 Car Scanner → 设置 → 适配器 → **WiFi** → IP `127.0.0.1`，端口 `35000` → 回主页点「接通」。

原理：`adb reverse` 把手机上的 127.0.0.1:35000 转发到 PC 的 35000，走 USB，不走 WiFi。
不怕 VPN、不怕跨网段、不怕防火墙。已验证可从手机侧直接拿到 `ELM327 v1.5`。

### 方案 B：同一局域网

1. 手机和 PC 必须在**同一网段**。本机现状：PC `192.168.31.35`、手机 `192.168.31.210`，
   同属 `192.168.31.0/24`，已实测直连可用。若 PC 换回有线 `192.168.1.x` 则不通。
2. 防火墙已加持久规则 `OBD Simulator 35000`（入站 TCP 35000，专用/域网络）。
3. Car Scanner → 适配器 → WiFi → `192.168.31.35` : `35000`（PC 的 IP 用 `ipconfig` 确认，
   DHCP 可能会变）。

### 车型要选通用

Car Scanner 里车型请选 **OBD-II / EOBD（通用）**。选具体车型（如 Zeekr 7x）时，App 会按
厂商 profile 发一堆 Mode 22 私有 PID，模拟器大部分回 `NO DATA`，界面会「连上但没数据」。

## 支持范围

- **AT 命令**：`ATZ ATWS ATI AT@1 AT@2 AT@3 ATE ATL ATS ATH ATSP ATDP ATDPN ATRV ATIGN
  ATCAF ATCFC ATCRA ATSH ATST ATAL ATNL ATM ATAT ATBD ATBI ATBRD ATBRT ATCEA ATCS ATCV
  ATD ATFE ATIB ATIIA ATJE ATJHF ATJS ATJTM ATKW ATLP ATPB ATPP ATR ATRA ATSR ATTA ATTP
  ATWM ATDM1 ATFC*`，未知命令回 `?`。
- **Mode 01**：49 个 PID，值随时间变化（转速 / 车速 / 水温 / 进气温度 / MAF / 节气门 /
  负荷 / 燃油修正 / 氧传感器 / 催化温度 / 电压 / 油量 / 里程 …）。`0100/0120/0140/0160`
  的位图由支持表自动推导。
- **Mode 02**：冻结帧，返回当前值（`42 <帧号> <PID> …`）。
- **Mode 03 / 07 / 0A**：故障码 / 待定码 / 永久码；`04` 清码。
- **Mode 09**：`0902` VIN（17 字节，多帧 ISO-TP）、`0904` CalID、`0906` CVN、`090A` ECU 名。
- **Mode 21 / 22**：`22 F1 90` VIN、`22 F4 0D` 里程，其余按请求回两字节伪值。
- **ISO-TP**：`ATCAF1`（默认）输出合并后的整行；`ATCAF0` 输出原始帧（首帧 `10 xx` +
  连续帧 `21/22/23 …`），可用来验证 App 自己的多帧拼包逻辑。
- **UDP 35000**：收到探测包回 `ELM327 v1.5`，兼容广播发现（`--no-udp` 关闭）。

## 自测

```bash
python tools/test_sim.py 127.0.0.1 35000
```

按 Car Scanner 的初始化顺序跑 49 条命令，逐条打印响应。全绿说明模拟器没问题，
连不上的话问题一定在链路（VPN / 网段 / 防火墙 / App 里填的 IP）。

## 常见故障

| 现象 | 原因 |
|---|---|
| 手机连不上，PC 自测正常 | 不同网段；或 **MIUI 联网控制把 App 的 uid 整个 REJECT 了**（见下节） |
| 连上就断，模拟器日志一条命令都没有 | App 在探测端口，或被 VPN 的 tun0 劫持 → 关 VPN 或改用 adb reverse |
| ELM 已连接 / ECU 已断开 | 协议帧格式不对：`ATH1` 时必须带 PCI 字节（`7E8 06 41 00 …`） |
| 连上但所有值都是 `--` | 车型选了具体品牌，全在发 Mode 22 → 换成通用 OBD-II |
| 端口被占用 | 旧的 `elm_sim.py` 还活着：`Get-NetTCPConnection -LocalPort 35000` 找 PID 后结束 |

## MIUI / HyperOS 会静默掐断 App 的外网（本机实际踩到）

现象：手机能 ping 通、`adb shell nc` 能连上电脑 35000，但 App 一点「接通」就报
"无法与 ELM327 建立连接"，**模拟器一条命令都收不到**。抓包（raw socket）确认手机没发出任何包。

根因是 MIUI「联网控制」给该 uid 装了一条 OUTPUT REJECT：

```bash
iptables  -S | grep <uid>   # -A OUTPUT -m owner --uid-owner 10322 -j REJECT --reject-with icmp-port-unreachable
ip6tables -S | grep <uid>   # 同上，icmp6-port-unreachable
```

`uid` 用 `dumpsys package com.ovz.carscanner | grep userId` 查（本机 10322 = u0_a322）。

临时解封（重启后 MIUI 可能重新加回）：

```bash
adb shell su -c "iptables -D OUTPUT -m owner --uid-owner 10322 -j REJECT --reject-with icmp-port-unreachable"
adb shell su -c "ip6tables -D OUTPUT -m owner --uid-owner 10322 -j REJECT --reject-with icmp6-port-unreachable"
```

永久解法：安全中心 → 网络助手 → 联网控制 → 找到 Car Scanner → 允许「WLAN + 数据」。
（或 设置 → 应用管理 → Car Scanner → 流量使用 → 联网控制。）

这条规则只拦该 App 自己发出的包，`adb shell`、`nc`、浏览器都不受影响 ——
所以「别人能连、就这个 App 连不上」是这个问题的典型指纹。

## 有过的坑（实现层面）

- **响应格式**：`ATH1` 打开时，真实 ELM327 显示的是**带 PCI 的原始 ISO-TP 帧**，
  即 `7E8 06 41 00 BE 3F B8 13`；`ATS0` 关空格后是 `7E8064100BE3FB813`。
  早期版本只发 `7E8 41 00 …`（无 PCI），Car Scanner 会认为解析失败，`0100` 连问几十遍后
  判定「ELM 已连接但 ECU 连不上」。
- **`ATDPN`**：自动协议成功识别后应回 `A6`（A=自动，6=ISO 15765-4 CAN 11/500），
  不能回 `A0`。
- **非 CAN 协议**：`ATSP1..5`（J1850 / ISO9141 / KWP）一律回 `NO DATA`，
  否则 App 会在错误协议上收到 CAN 帧，永远收敛不了。
- **多帧**：`0902` 的 VIN 是 20 字节，必须首帧 `10 14 …` + 连续帧 `21/22 …`。

## 和 Car Scanner 的关系

这个模拟器只提供**标准 OBD-II 语义**，不包含 Car Scanner 自己的车型 PID 库（那部分是 AES
密文，见 `docs/carscanner-audit.md`）。它的用途是让任何 OBD App 有一个可复现的"车"，
用于联调连接流程、PID 解析、多帧拼包、故障码读写。
