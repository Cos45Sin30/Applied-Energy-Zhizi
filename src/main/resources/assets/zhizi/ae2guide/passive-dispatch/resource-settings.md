---
navigation:
  parent: passive-dispatch/index.md
  title: Resources, Filters, and Quantities
  icon: zhizi:dispatch_panel_part
  position: 50
---

# Resources, Filters, and Quantities

Complete [the first transfer](first-transfer.md). Edit these settings in a device/channel cell.

## 1 · Choose the resource

![Channel resource icons](zhizi:passive-dispatch/tutorial/channel.png)

Each channel handles one resource type. Items, fluids, and FE cover basic transfers. Chemicals, Source, and mana depend on [the version and integrations](versions.md). FE needs no item mark.

## 2 · All resources or filtered output

Open the source cell. Choose all-resource output to move any available resource of that type. Choose filtered output to reveal the filters. Items, fluids, and chemicals each have five marking groups. Drag a resource from inventory or enter a registry ID or `#Tag`. The white field includes matches and the black field excludes them.

Marks do not consume the inventory item. Tags with several matches cycle their preview. **Device script labels** identify machines; **resource IDs/Tags** filter contents.

## 3 · Amount, unit, and retained stock

![A source, B extraction mode, C amount per round and retained stock](zhizi:passive-dispatch/tutorial/extract.png)

Choose a unit before filling in the two fields at **C**. This example extracts up to 8 items per round and reserves 0 in the source. For energy, select FE, kFE, or MFE. New cells inherit the saved channel unit.

## 4 · Limit main-network calls

Open the channel cell in the **ME Main Network** row. Enter the maximum per round below the desired marking group. Leave it blank to allow all matching stock. If a resource matches several groups, the first matching group from the top sets the limit.

## 5 · Source and mana

![Purple Source and cyan mana icons](zhizi:passive-dispatch/tutorial/channel.png)

Touch compatible Ars Nouveau Source Jars or Botania mana pools with interfaces, then configure source and destination cells. ME Source storage needs Ars Energistique; ME mana storage needs Applied Botanics. Bigger AE2 Source cells use the Ars Energistique type. Hover over an unavailable icon to check its dependency.
