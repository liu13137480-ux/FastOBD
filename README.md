# FastOBD

**Android 车况仪表盘** —— 用一部旧手机或车机，把车的实时数据变成一块可自定义的仪表盘。

支持 OBD-II 适配器（蓝牙 / USB / Wi-Fi），横竖屏自适应，桌面悬浮栏，以及 0-50 / 0-100 / 0-150 加速测试。

> 纯手工构建，不依赖 Gradle。一个 `build.sh` 从源码直接出 APK。

![主界面](docs/screenshots/main-landscape.png)

---

## 功能

### 实时数据卡片
- 内置 **97 项**可显示参数：转速、车速、冷却液温度、燃油液位、进气温度、点火提前角、电瓶电压、空燃比、氧传感器、变速箱油温等
- 卡片可 **拖动排序**、**双击更换数据项**、长按编辑
- 每张卡片右下角标注数据来源（OBD / 计算 / 传感器 / 车型库）
- 字号 8–150 可调，图标 / 名称 / 数值 / 单位可分别设置，也可一键统一
- 数值颜色、单位颜色、图标颜色、卡片底色、背景色全部可自定义

### 五种数据来源
| 来源 | 说明 |
|---|---|
| 标准 OBD-II | SAE J1979 标准 PID，所有 2001 年后汽油车通用 |
| 厂商 Mode 22 | 车型库提供的品牌专有 PID |
| 手机传感器 | 加速度计、陀螺仪、气压计、GNSS，可算俯仰 / 侧倾 / 坡度 / G 值 |
| 计算值 | 瞬时油耗、百公里油耗、续航、功率估算 |
| GPS | 车速、海拔、卫星数、定位精度 |

### 四种连接通道
- **Bluetooth SPP**（经典蓝牙，多数 ELM327）
- **Bluetooth LE**（HM-10 / Nordic UART）
- **USB OTG**（CDC、CH340、CP2102、FTDI、PL2303）
- **Wi-Fi**（IP + 端口）

协议自动协商（ISO 15765 CAN / ISO 9141 / KWP），也可手动锁定 11/500、29/500 等。

### 加速测试
![加速测试](docs/screenshots/speed-landscape.png)

- 0-50 / 0-100 / 0-150 三档，长按可改区间
- 5 秒倒数 + 蜂鸣提示，圆环实时速度 + 大计时器
- 达到目标速度自动记录，按暂停停止计时
- 历史成绩持久化，带日期时间，长按单条删除 / 长按标题清空
- 只有真正跑到目标速度才落记录，不会产生假成绩

### 桌面悬浮栏
- 悬浮在任意界面之上，可拖动、可锁定
- 锁定后完全穿透，点它不会挡住下面的按钮
- 横向 / 竖向自适应，宽度支持整屏、比例、自适应三档
- 显示项、前缀（图标 / 名称）、时间、贴边方式均可配置

### 其它
- 故障码读取 / 清除（通用 P0/C0/B0/U0 码带中文释义）
- CAN 总线监视与日志导出
- 深色 / 浅色主题，主题色可自定义
- 横竖屏、手机 / 平板 / 车机自适应
- 无账号、无联网上传

---

## 支持的车型

- **通用 OBD-II**：不选车型即可读取标准参数（所有汽油车通用）
- **车型库**：覆盖 **166 个品牌 / 1304 个车型配置**，含大众、丰田、本田、比亚迪、吉利、长安、奇瑞、哈弗等主流品牌
- 选择具体车型后，可读取该车的品牌专有 PID（如变速箱油温、DPF 状态等）

> 车型库为社区整理的配置文件，不同年款、不同 ECU 可能与本表存在差异，实际可用项以车辆返回为准。

![设置](docs/screenshots/settings-portrait.png)

---

## 安装

1. 到 [Releases](../../releases) 下载最新的 `FastOBD-x.y.z.apk`
2. 允许「安装未知来源应用」后安装
3. 首次启动授予**定位权限**（Android 要求扫描蓝牙设备必须开定位）
4. 连接适配器：设置 → 连接 → 选择 Bluetooth SPP / BLE / USB / Wi-Fi
5. 没有适配器也可以先点「模拟」看界面效果

**系统要求**：Android 6.0（API 23）及以上。

---

## 构建

不需要 Android Studio，只要 SDK + JDK：

| 依赖 | 版本 |
|---|---|
| JDK | 8+（`javac --release 8`） |
| Android SDK | build-tools 36.1.0、platform android-34 |
| Python | 3.x（构建脚本用它合并 dex） |

```bash
# 1. 先按自己的环境修改 build.sh 顶部的 SDK / BT / ANDROID_JAR 三个路径
# 2. 然后
cd FastOBD
unset MSYS2_ARG_CONV_EXCL   # 不 unset 会导致 aapt2 参数被 MSYS 转义改写
bash build.sh
```

产物：`out/FastOBD-x.y.z.apk`

构建流程：`aapt2 compile → aapt2 link → javac → d8 → 合并 dex → zipalign → apksigner`。

首次构建会自动生成 `debug.jks`（口令 `android`）。要正式发布请换成自己的签名。

Windows 用户也可以用 `build.ps1`（PowerShell 版）。

> 如果下载到的副本里 `assets/dd2` 显示为 `dd2.tar.gz`（网页上传的精简版），先执行 `bash setup.sh` 解压数据文件，再构建。

---

## 项目结构

```
FastOBD/
├── AndroidManifest.xml
├── build.sh / build.ps1        构建脚本（版本号在 build.sh 顶部）
├── src/com/fastobd/app/        38 个 Java 源文件
├── res/                        资源（图标为矢量 drawable）
├── assets/dd2/                 车型与 PID 字典
│   ├── index.json              品牌 → 车型 → 组号
│   └── g/<组号>.json.gz        组内 PID 定义
├── docs/                       数据说明与截图
└── vendor/opendbc/             opendbc 0.3.1（参考，不参与编译）
```

核心文件：

| 文件 | 职责 |
|---|---|
| `MainActivity` | 主界面、卡片网格、底部操作栏 |
| `SettingsActivity` | 设置页（连接 / 车辆 / 悬浮 / 显示 / 权限 / 关于） |
| `SpeedActivity` | 加速测试 |
| `OverlayService` + `FlowLayout` | 桌面悬浮栏 |
| `CardPaint` / `CardStyle` / `CardPreview` | 卡片测量、绘制、字号与配色 |
| `DDLib` | 车型库读取与 PID 解析 |
| `Elm327Client` + `*Transport` | ELM327 协议与四种通道 |
| `DataCatalog` / `PidTable` | 97 项数据参数表与分类 |

---

## 免责声明

- 本软件按「现状」提供，不保证数据准确性与可用性
- 显示的车辆数据仅供参考，**不能替代专业诊断设备或维修判断**
- **请勿在驾驶过程中操作界面**，所有设置请在停车后进行
- 因使用本软件导致的车辆故障、数据丢失或人身伤害，作者不承担责任
- 通过非官方渠道刷写 ECU、修改车辆参数有风险，后果自负

## 隐私

- 不收集任何个人信息，不需要注册账号
- 不向任何服务器上传数据
- 定位权限仅用于蓝牙扫描与 GPS 车速，数据只在本地使用
- 所有配置保存在本机 `SharedPreferences`

## 致谢

- [opendbc](https://github.com/commaai/opendbc) —— 车辆 CAN 信号定义与协议参考（MIT）
- ELM327 生态与诸多开源 OBD 项目的公开资料

## 许可证

[MIT](LICENSE) © 2026 liu13137480-ux
