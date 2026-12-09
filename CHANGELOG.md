# 更新记录 / Changelog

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
