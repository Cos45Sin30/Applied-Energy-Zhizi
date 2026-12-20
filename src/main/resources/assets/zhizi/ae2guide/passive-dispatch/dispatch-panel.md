---
navigation:
  parent: passive-dispatch/index.md
  title: Passive Dispatch Panel
  icon: zhizi:dispatch_panel_part
  position: 30
item_ids:
  - zhizi:dispatch_panel_part
  - zhizi:dispatch_panel
---

# Passive Dispatch Panel

Mount the panel on a main-network or dispatch-subnet cable and right-click it. It uses no AE channel or idle energy. [First transfer](first-transfer.md).

## 1 · Read rows and columns

![A channel column, B device rows, C device cells](zhizi:passive-dispatch/tutorial/matrix.png)

Choose a channel at the top **A** and find the device on the left **B**. Select their intersection **C** to set the task. A device can perform different tasks in different channels.

## 2 · Find and manage channels

![A item type, B rule and program controls, C channel period](zhizi:passive-dispatch/tutorial/channel.png)

A configured channel shows its relevant devices. An empty channel shows all devices. **∞** always restores all channels. Device search matches names, script labels, pinyin, and initials. Toggle search memory to keep or clear the query next time.

Rename, choose type, set period, or pause a channel. Paste only into a completely empty channel. Deleting requires confirmation and removes its settings. Valid changes save automatically.

## 3 · Find the operation you need

- [Filters, retained stock, and main-network limits](resource-settings.md)
- [Timing, redstone, conditions, and world actions](logic-automation.md)
- [Scripts, labels, and associations](scripts.md)
- [Integrated Dynamics variable cards](integration-panel.md)
- [Wireless setup and troubleshooting](wireless-diagnostics.md)

Small windows show fewer rows and columns; scroll to the rest. Reopening restores the last valid page and position.
