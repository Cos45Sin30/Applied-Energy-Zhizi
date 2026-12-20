# 更新记录 / Changelog

## 1.21.1.1 — 2026-12-20

### 中文

适用于 Minecraft 1.21.1、NeoForge 21.1.x（最低 21.1.169） 和 Java 21。需要 AE2 19.2.20 和 GuideME。

- 修复 ME 调配器在断开主网与子网之间的错误连线后，仍可能一直显示短接并停止调配的问题。
- 同一个合法子网可以连接调配器的多个面。网络启动并稳定 20 个游戏刻后，调配器会重新核对连接并清除失效的短接记录。主网和子网仍然相连时，保护机制继续生效。
- 更新中英文 GuideME 教程，补充 8 张标注图，说明子网接线、首次搬运、频道设置和无线故障排查。
- 本次开始采用四段版本号。请在升级时移除旧版智子 JAR，避免重复加载。

### English

For Minecraft 1.21.1, NeoForge 21.1.169 or later in the 21.1 series, and Java 21. Requires AE2 19.2.20 and GuideME.

- Fixed an ME Dispatcher issue that could keep transfers stopped after a mistaken connection between the main network and the subnet was removed.
- A valid subnet can connect to multiple faces of one dispatcher. Once the network has booted and stayed stable for 20 game ticks, the dispatcher checks the connections and clears stale short-circuit warnings. A real connection between the main network and the subnet still stops transfers.
- Updated the English and Chinese GuideME tutorials with eight annotated images covering subnet wiring, first transfers, channel setup, and wireless troubleshooting.
- This release introduces four-part version numbers. Remove the previous Zhizi JAR when upgrading to avoid loading two copies.

## 1.12.0 — 2026-12-14

### 中文

Minecraft 1.21.1，NeoForge。

- 修正红石调配切换后的搬运问题，更新调配面板布局、按键和代码复制。新增 AEZZ 配置导出，保留兼容的 SFM 脚本联动。
- 逻辑集成面板使用集成动力变量卡，支持智子逻辑和集成动力常量。缺少前置时隐藏相关联动物品。
- 接入 Ars Nouveau 魔源、Botania 魔力，以及兼容 AE2 附属的主网存储。新增 30 本书籍的数据和中英文 GuideME 说明。

### English

Minecraft 1.21.1, NeoForge.

- Fixed resource routing after changing redstone mode, refreshed the panel and its controls, and added AEZZ configuration export alongside compatible SFM scripts.
- The Logic Integration Panel uses Integrated Dynamics Variable Cards for Zhizi logic and Integrated Dynamics constants. Related integration items are hidden when their dependency is absent.
- Added Ars Nouveau Source and Botania Mana routing with optional AE2 storage integrations, 30 book entries, and updated Chinese and English GuideME pages.

## 0.1.1 — 2026-12-09

- Minecraft 1.21.1 的 NeoForge 依赖改为 `[21.1.169,21.2)`，修复 21.1.247 等补丁版本被拦截的问题。最低版本依据必需前置 AE2 19.2.20 的要求。
- 备忘录使用最低支持版本已有的容器检查接口。
- NeoForge 21.1.169 和 21.1.247 的编译、335 项单元测试及资源检查通过。

- Allow NeoForge `[21.1.169,21.2)` for Minecraft 1.21.1, fixing the exact-version restriction that blocked 21.1.247. The lower bound follows AE2 19.2.20.
- Use the notebook container check available in the minimum supported version.
- Compilation, 335 unit tests, and resource validation passed on NeoForge 21.1.169 and 21.1.247.

## 0.1.0 — 2026-12-08

- 首个公开版本。ME 调配器、逻辑接口与逻辑调配面板支持按频道调配资源和处理红石逻辑。
- 调配面板按窗口尺寸调整可见频道和设备行数，保留背包、调配卡区和 JEI 空间。
- 可选联动支持 SFM 标签枪与部分脚本，以及集成动力环境下的逻辑集成面板。内置中英文 GuideME 说明。
- 备忘录支持个人待办、计时和方块上的备忘气泡。

---

- First public release. The ME Dispatcher, Logic Interfaces, and Dispatch Panel route resources and handle redstone by channel.
- The panel adapts the number of visible channels and device rows to the window while preserving the inventory, card storage, and room for JEI.
- Optional integrations support SFM labels and selected scripts, and unlock the Logic Integration Panel with Integrated Dynamics. In-game GuideME pages are available in Chinese and English.
- The Memo Notebook supports personal notes, timers, and notes attached to blocks.
