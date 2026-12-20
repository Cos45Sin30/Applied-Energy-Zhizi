---
navigation:
  parent: passive-dispatch/index.md
  title: Code, Device Labels, and Associations
  icon: zhizi:dispatch_panel_part
  position: 70
---

# Code, Device Labels, and Associations

Complete a manual transfer first. Device labels name machines; resource IDs identify what to move.

## 1 · Use the correct code entry

Copy a supported script to the clipboard, then select **⇩** at the top of the panel to import it. **⇧** copies the saved channels, device cells, filters, and logic as Zhizi JSON. Look for `format: zhizi:dispatch` and `version: 1`. Keep a separate copy of the original script.

On Minecraft 1.21.1, install SFM to use the SFM entry.

In historical 26.x releases, players without SFM could use the AEZZ entry to access built-in script features. They could also right-click an interface with an empty hand to edit device labels. This project builds only for 1.21.1. Separate 26.x sources have been located and still need verification. New 26.x releases remain on hold. See [version differences](versions.md).

## 2 · Bind labels to populate routes

After importing, match each device name in the script to its label. With SFM, record the corresponding positions in the Label Gun and right-click the dispatcher with it. Saved scripts populate matching routes in the background without reopening the panel. A label next to the main connection may refer to the ME main-network row.

Unbound labels wait for matching devices. An omitted resource filter means all resources of that type, so its mark remains empty. Comments do not alter execution.

## 3 · Check associations and quantities

Check the source and destination cells in script order. Each association slot should connect the inputs and outputs of the same route. Routes can share a channel if the resource type matches and their cells do not conflict. For a label covering several devices, `INPUT 64 FROM ...` shares 64 across them. `FROM EACH` allows 64 per source.

## 4 · Periods, FORGET, and faces

![C shows the channel period. Script routes can have their own EVERY periods.](zhizi:passive-dispatch/tutorial/channel.png)

Inside one `EVERY … END`, `FORGET` clears registered inputs while preserving the block's tick or redstone trigger. `FORGET label` clears selected inputs. Later outputs use the remaining sources in script order.

`EVERY TICKS DO` and `EVERY 1 TICKS DO` use one game tick. Omitted faces, `NULL SIDE`, and `EACH SIDE` map to the interface contact face. Unsupported content reports original line numbers. Keep the original script for scope/order-dependent routes, which cannot be fully exported again.

## 5 · Clear imported data

Use **⇧** to copy any settings you want to keep. The Label Gun slot reads saved labels. Select **×** to the right of that slot and confirm to remove imported labels, positions, pending routes, and imported channels.
