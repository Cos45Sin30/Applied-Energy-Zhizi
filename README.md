# 智子 / Applied Energy: Zhizi

**Minecraft 1.21.1 · NeoForge 21.1.x ≥ 21.1.169 · Java 21 · Applied Energistics 2 19.2.20**

作者 / Author — Cos45Sin30  
QQ 反馈群 / QQ support group — 716030487

![智子主题图 / Zhizi theme](art/zhizi-theme.png)

## 主要介绍 / Overview

智子是 Applied Energistics 2 的自动化附属。用 ME 调配器隔开 ME 主网和调配子网，把逻辑接口贴到机器或容器上，再用逻辑调配面板集中配置提取、插入、资源筛选和红石控制。调配频道可处理物品、流体、FE 和红石。化学品、魔源和魔力调配需要相应的兼容模组和机器能力。调配面板会根据窗口尺寸调整显示的频道和设备数量。

Zhizi is an automation add-on for Applied Energistics 2. Keep your ME network and dispatch subnet on separate cables, mount Logic Interfaces against machines or containers, and use the Dispatch Panel to configure extraction, insertion, filters, and redstone control. Dispatch channels handle items, fluids, FE, and redstone. Chemical, Source, and Mana transfers require compatible mods and machine ports. The panel adjusts its visible channels and device rows to the window size.

智子的设计参考了 XNet、超级工厂管理器和集成动力。我们从 XNet 的控制器借鉴了集中管理设备的思路。一列代表一条调配频道，设备与频道交叉格负责各自的输入输出。智子把这个布局用在 AE2 的线缆与主子网结构中，基础自动化依赖 AE2，GuideME 提供游戏内指南。游戏内可在 AE2 指南的「被动调配网络」章节查看接线方式。

Zhizi takes design inspiration from XNet, Super Factory Manager, and Integrated Dynamics. XNet's controller shows how a single screen can organize device connections by channel. Zhizi adapts that idea to AE2 cables and subnets, with each device-and-channel cell holding its own settings. Base automation uses AE2. GuideME provides the in-game guide. See **Passive Dispatch Network** in the in-game AE2 guide for wiring instructions.

## SFM 联动 / Super Factory Manager integration

安装超级工厂管理器后，可以把标签枪记录的标签和坐标上传到 ME 调配器。调配面板可以导入受支持的 SFM 脚本，为设备建立调配频道、输入输出和资源筛选。匹配设备后，调配器在后台应用已导入的路线。可转换的配置也可复制为 SFM 代码。导入遇到不支持的语句时会给出行号。

With Super Factory Manager installed, upload the Label Gun's device labels and positions to the ME Dispatcher. Import supported SFM scripts to configure channels, device inputs and outputs, and resource filters. The dispatcher applies imported routes in the background as matching devices become available. Compatible panel configurations can also be copied as SFM code. Import errors identify the lines that cannot be converted.

## 集成动力联动 / Integrated Dynamics integration

安装集成动力后可合成逻辑集成面板。面板支持把智子的变量与规则写入集成动力变量卡，并读取集成动力的常量。将卡片装入调配器后，可在设备与频道的交叉格中引用。

With Integrated Dynamics installed, craft the Logic Integration Panel to write Zhizi variables and rules onto Integrated Dynamics Variable Cards and read Integrated Dynamics constants. Store the card in the dispatcher and reference it in a device-and-channel cell.

## 1.21.1.1 更新 / What’s new

拆除误接主网的线路后，同一个合法子网可以继续连接调配器的多个面。网络启动并稳定 20 个游戏刻后，调配器会重新检查网络并解除已失效的短接警报。中英文 GuideME 教程新增 8 张标注图。

After you remove an accidental link to the main network, one valid subnet can stay connected to several dispatcher faces. Once the network has booted and remained stable for 20 game ticks, the dispatcher checks the connection and clears stale warnings. The English and Chinese GuideME tutorials now include eight annotated images.

[完整更新记录 / Full changelog](CHANGELOG.md)

## 下载 / Download

按 Minecraft 版本选对应的 NeoForge 文件。 / Select the NeoForge file for your Minecraft version.

| Minecraft | 智子 / Zhizi | Java | AE2 | GuideME |
| --- | --- | --- | --- | --- |
| 1.21.1 | 1.21.1.1 | 21 | 19.2.20 | 21.1.22 |
| 26.1.2 | 26.1.2 | 25 | 26.1.15-beta | 26.1.17-beta |
| 26.2 | 26.2.2 | 25 | 26.2.1-alpha | 26.2.2-alpha |
| 26.3 | 26.3.2 | 25 | 26.3.3-alpha | 26.3.7-alpha |

[CurseForge 下载 / Download on CurseForge](https://www.curseforge.com/minecraft/mc-mods/applied-energy-zhizi) · [GitHub Releases](https://github.com/Cos45Sin30/Applied-Energy-Zhizi/releases)

## 构建 / Build

使用 Java 21 运行 `./gradlew check jar`。Windows 使用 `gradlew.bat check jar`。成品位于 `build/libs`。

Run `./gradlew check jar` with Java 21. On Windows, use `gradlew.bat check jar`. The output is in `build/libs`.

## 许可 / License

智子自有代码采用 MIT。自制素材保留所有权利。  
Zhizi's original code is MIT-licensed. All rights are reserved in its original assets.
