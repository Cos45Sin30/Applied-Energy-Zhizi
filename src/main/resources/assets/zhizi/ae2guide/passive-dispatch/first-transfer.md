---
navigation:
  parent: passive-dispatch/index.md
  title: "First Transfer: One Channel, Two Devices"
  icon: zhizi:dispatch_panel_part
  position: 2
---

# First Transfer: One Channel, Two Devices

Finish [the wiring example](subnet-setup.md) and put cobblestone in the source container. No script, Label Gun, or variable card is needed.

## 1 · Choose an item channel

![A item type, B rule and program controls, C channel period](zhizi:passive-dispatch/tutorial/channel.png)

Select an unused channel number and choose the item icon **A**. Check **B**. If the buttons offer to pause the rule and disable the program, both are active. **C** sets the interval between rounds, shown here as 20 ticks.

## 2 · Extract from the source

![A source chest, B extract, C amount per round and retained stock](zhizi:passive-dispatch/tutorial/extract.png)

Open the source cell in this channel. Check that **A** identifies the chest and select the up arrow **B** to extract. Use all-resource output with only cobblestone in the chest. The example at **C** extracts 8 per round and retains 0.

## 3 · Insert into the destination

![A destination barrel, B insert, C redstone dispatch off](zhizi:passive-dispatch/tutorial/insert.png)

Open the destination cell in the **same column**. Check that **A** identifies the barrel. Select the down arrow **B** to insert. Leave redstone dispatch **C** off and skip condition cards. Valid changes save automatically.

## 4 · Check the result

![A cobblestone received in the destination](zhizi:passive-dispatch/tutorial/result.png)

Open the destination. Cobblestone at **A** proves the transfer worked. If nothing moves, follow [the checks](wireless-diagnostics.md) before rebuilding the channel.

**Next:** [Filters and quantities](resource-settings.md) or [panel controls](dispatch-panel.md).
