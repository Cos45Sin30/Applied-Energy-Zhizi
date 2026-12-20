---
navigation:
  parent: passive-dispatch/index.md
  title: 版本与联动
  icon: zhizi:dispatch_panel_part
  position: 40
---

# 版本与联动

安装与 Minecraft 对应的智子和 GuideME。通用接线、物品、流体、FE、红石及逻辑频道按入门和专题操作。

本工程仅构建 Minecraft 1.21.1 版。26.1.2、26.2 和 26.3 的源码和构建配置已在独立工作树中找到，仍需逐版验证。26.x 暂停新发行。下文的 26.x 功能说明仅供使用历史发行包的玩家参考。

## 1.21.1

智子 1.21.1.1 使用 Java 21、AE2 19.2.20；支持 NeoForge 21.1.169 起的 21.1.x。SFM 脚本和标签枪需要安装 SFM；AEZZ 内置入口不是此版本的主要流程。集成动力提供变量卡面板。化学品能力取决于 Mekanism；ME 主网化学品还需要 Applied Mekanistics。魔源与魔力联动见[资源设置](resource-settings.md)。

## 26.1、26.2、26.3 历史发行

历史版本使用 Java 25，并配套相应的 NeoForge、AE2 与 GuideME 构建。这些分支曾提供受支持的 SFM 脚本转换及标签功能。集成动力为可选联动，存在时启用变量卡。无 SFM 时可使用 AEZZ 入口。SFM 标签枪外部交互仍需兼容 SFM。

历史版本包含魔源和魔力适配。具体可用模组、API 与配对版本须在相应游戏版本检查，不能仅凭频道图标推定运行成功。化学品路由当时不可用。

| 目标 | 智子版本系列 | 状态与说明 |
| --- | --- | --- |
| Minecraft 1.21.1 | 1.21.1.1 | 当前源码目标；Java 21、NeoForge 21.1.x |
| Minecraft 26.1 | 26.1.x | 保留历史包，独立源码待验证，暂停新发行 |
| Minecraft 26.2 | 26.2.x | 保留历史包，独立源码待验证，暂停新发行 |
| Minecraft 26.3 | 26.3.x | 保留历史包，独立源码待验证，暂停新发行 |

跨 Minecraft 大版本升级世界前先备份；既有世界迁移仍需独立验证。
