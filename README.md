# 智子 / Applied Energy: Zhizi

**Minecraft 26.1.2 / 26.2 / 26.3 · NeoForge · Java 25 · Applied Energistics 2 · GuideME**

作者 / Author — Cos45Sin30

QQ 反馈群 / QQ support group — 716030487

![智子主题图 / Zhizi theme](art/zhizi-theme.png)

## 主要介绍 / Overview

智子是 Applied Energistics 2 的自动化附属。用 ME 调配器隔开 ME 主网和调配子网，把逻辑接口贴到机器或容器上，再用逻辑调配面板集中配置提取、插入、资源筛选和红石控制。调配频道可处理物品、流体、FE 和红石。本分支的 26.x 构建暂未启用化学品调配。调配面板会根据窗口尺寸调整显示的频道和设备数量。

Zhizi is an automation add-on for Applied Energistics 2. Keep your ME network and dispatch subnet on separate cables, mount Logic Interfaces against machines or containers, and use the Dispatch Panel to configure extraction, insertion, filters, and redstone control. Dispatch channels handle items, fluids, FE, and redstone. Chemical routing is currently disabled in the 26.x builds on this branch. The panel adjusts its visible channels and device rows to the window size.

智子的设计参考了 XNet、超级工厂管理器和集成动力。我们从 XNet 的控制器借鉴了集中管理设备的思路。一列代表一条调配频道，设备与频道交叉格负责各自的输入输出。智子把这个布局用在 AE2 的线缆与主子网结构中，基础自动化需安装 AE2 和 GuideME。游戏内可在 AE2 指南的「被动调配网络」章节查看接线方式。

Zhizi takes design inspiration from XNet, Super Factory Manager, and Integrated Dynamics. XNet's controller shows how a single screen can organize device connections by channel. Zhizi adapts that idea to AE2 cables and subnets, with each device-and-channel cell holding its own settings. The base automation requires AE2 and GuideME. See **Passive Dispatch Network** in the in-game AE2 guide for wiring instructions.

## SFM 联动 / Super Factory Manager integration

调配面板内置标签编辑，可以直接导入受支持的 SFM 脚本，为设备建立调配频道、输入输出和资源筛选。匹配设备后，调配器在后台应用已导入的路线。可转换的配置也可复制为 SFM 代码。导入遇到不支持的语句时会给出行号。安装兼容的超级工厂管理器后，还可把标签枪记录的标签和坐标上传到 ME 调配器。

Edit labels and import supported SFM scripts directly in the Dispatch Panel to configure channels, device inputs and outputs, and resource filters. The dispatcher applies imported routes in the background as matching devices become available. Compatible panel configurations can also be copied as SFM code. Import errors identify the lines that cannot be converted. If a compatible Super Factory Manager version is installed, you can also upload the Label Gun's device labels and positions to the ME Dispatcher.

## 集成动力联动 / Integrated Dynamics integration

安装集成动力后可合成逻辑集成面板。它参考集成动力的逻辑编程器和变量卡工作方式，在同一界面选择表达式、填写数值或拖入资源标记，再用纸编码成调配卡。把调配卡放入调配器共享的卡区后，便可在逻辑调配面板的设备格中引用。

With Integrated Dynamics installed, you can craft the Logic Integration Panel. Inspired by its Logic Programmer and Variable Cards, the panel lets you select expressions, enter values, or drag in resource marks, then encode the result from paper onto a Dispatch Card. Store the card in the dispatcher's shared inventory to link it to a device-and-channel cell.

## 下载 / Download

按 Minecraft 版本选择对应文件。 / Choose the file for your Minecraft version.

https://www.curseforge.com/minecraft/mc-mods/applied-energy-zhizi/files

## 构建 / Build

使用 Java 25 运行项目自带的 Gradle Wrapper。Windows 将 `./gradlew` 换成 `gradlew.bat`。
Use the Gradle wrapper with Java 25. On Windows, use `gradlew.bat` in place of `./gradlew`.

| Minecraft | 智子版本 / Zhizi version | 检查命令 / Check command |
| --- | --- | --- |
| 26.1.2 | 26.1.1 | `./gradlew check` |
| 26.2 | 26.2.1 | `./gradlew "-PzhiziTarget=26.2" check` |
| 26.3 | 26.3.1 | `./gradlew "-PzhiziTarget=26.3" check` |

## 许可 / License

智子自有代码采用 MIT。自制素材保留所有权利。

Zhizi's original code is MIT-licensed. All rights are reserved in its original assets.
