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

## Quick start

Right-click the panel to open an accessible [ME Dispatcher](dispatcher.md). If more than one is available, use **Management and Diagnostics** to choose one. The panel can be attached to the main network or its dispatch subnet and uses neither an AE channel nor standby power.

Devices run down the left side, and the numbered columns are logical channels. Select a channel's resource type, choose an **Extract** cell on a source, then choose an **Insert** cell on a destination in the same column. To filter by a resource, drag an item or a filled container into the marking slot. Marking leaves your inventory intact. FE channels transfer energy between machine faces that expose an FE connection and need no resource mark. Amounts can be entered in FE, kFE, or MFE.

![Compact dispatch panel with device channels, card storage, and JEI](zhizi:passive-dispatch/zhizi-compact-dispatch.png)

## Details

Select a numbered channel header to edit its name, resource type, and enabled state. Its unit and bulk-fill buttons apply to eligible empty device cells. Reopening a panel restores the last channel, device, search, and scroll position for this client session.

Select a configured channel to show only its device cells. Selecting a channel with no configured cells opens the all-channel view while keeping that channel selected for editing. Select **∞** to open the all-channel view at any time. Compact windows show fewer channels and device rows at once. The scrollbars still reach the rest of the grid. Cyan highlights indicate the selected channel or option.

### Copy dispatch code

Click **⇧** to copy the selected dispatcher's saved configuration as Zhizi JSON. The document includes channels, device cells, filters, logic conditions and actions, and dispatch card definitions. The header identifies it with `"format": "zhizi:dispatch"` and `"version": 1`. Use it to read or share configurations. The import control reads supported SFM scripts. The script controls show SFM with the mod installed and AEZZ without it. The SFM sidebar requires the mod. In its absence, right-click a logic interface with an empty hand to edit its device labels.

The 4 × 4 variable card inventory belongs to the selected ME Dispatcher. Encode an Integrated Dynamics variable card at the [Logic Integration Panel](integration-panel.md), store it here, then drag it into the variable card slot of the device/channel cell it should control. Removing a stored card pauses its linked cells. Returning it restores their references. Right-click the cell's card slot to clear its reference. Old saved variables and rules stay inactive. Bind a newly encoded card to restore logic to an affected cell.

If nothing moves, check which side the machine exposes, whether the destination has room, and whether the channel and program are enabled. Use diagnostics to check the dispatcher connection and the latest transfer result.

### Logic channels

Choose the 0/1 resource icon. Resource, block, environment, and device detectors can emit redstone or a binary logic signal. Leave redstone strength blank to disable that output. A detector duration of 0 follows the condition, 1 emits one tick, and larger values set a fixed pulse length. Comparisons list matching comparison-sample devices in the channel. The main ME grid can read stock, stored power and powered status, and can supply resources. Valid changes save automatically.

Set another cell to Trigger and bind one detector output. A blank binding listens to the channel's redstone. Break, place, dispense, and drop can run without a condition when the channel has no eligible detector outputs. For these four actions, 0 attempts every game tick and 1–1200 schedules another attempt at the interval while active. A detector-driven action pauses when its signal goes low.

Choose a world action or channel control under **Action type**. Attach a supply cell for place, dispense, or drop. A supply cell has separate item and fluid marks and tags. Placing a source fluid with a world block consumes 1 B. Dispense uses vanilla dispenser behavior and drop ejects item entities. Set the amount and unit per activation. Break drops at the target, with installed upgrades deciding tool tier and Silk Touch.

### Filters and channel controls

Item and fluid ports accept five filter groups on each end. A resource must satisfy each end's filter. A redstone insert port forwards the source strength when its level field is blank, or uses the configured value from 0 to 15.

Choose **Output All** to extract any resource of the channel's type. Choose **Filtered Output** to show the extraction filter groups.

Copy a channel and paste it into a completely empty channel. The channel delete button opens a small confirmation box. Both choices close the prompt.

### Redstone and timing

A redstone channel relays a source face to the adjacent output block. For a resource insert cell with Redstone Dispatch enabled, the dispatcher reads its six adjacent sides. One rising edge runs one batch. Regular resource transfers use the channel interval. Detectors update their outputs while their conditions hold at zero ticks, or emit a pulse for the configured duration.

With the rising-edge icon disabled, break, place, dispense and drop attempt once per configured interval while the trigger stays high. Zero means every game tick. Enable the icon to freeze the interval and attempt once per rising edge.

The server commits the dispatchers' redstone outputs together, then samples inputs for the next game tick. When two dispatchers are linked by redstone, a rule running each tick on the second dispatcher reads the signal committed the previous tick.

### SFM labels and scripts

Zhizi includes supported SFM script import, export and device label editing. The Label Gun and its slot require a compatible SFM version.

Right-click an ME Dispatcher with an SFM label gun to copy its label positions to that subnet. The dispatcher fills matching device cells for the imported script in the background, even with the panel closed. Logic interfaces match labels at their adjacent blocks, or by exact device name if no stored label matches. Select a device to add, remove, or find labels in the left sidebar. The device and label searches both accept SFM labels, pinyin, and pinyin initials. Device tooltips show each label on a separate line. Devices without item icons display three label characters or the last two Chinese characters. The icon above the device search toggles whether the panel remembers that query. The gun slot beside **⇧** writes label names to the gun. The × beside the slot clears imported labels, positions, queued routes, and imported channels after confirmation.

Label a device or cable directly touching the dispatcher on the main-network side. Its labels appear on the main ME row and match the device search. You can also import existing positions by using the label gun on the dispatcher. SFM routes and supported stock conditions use ME storage for these labels. This branch supports item and fluid storage.

The clipboard import uses NAME as the title beside the device search. EVERY applies to the entire transfer route. EVERY REDSTONE PULSE reads the dispatcher input. Omitted faces and NULL SIDE map to the interface contact. Unsupported expressions report their source line.

Each resource type first reserves one available channel. Linked cells show the SFM label and source line. Routes of the same resource type can share a channel when their device cells are compatible. A source can link to several outputs. A single output statement can share a cell among its sources when its face, filters, interval and redstone trigger agree. Conflicting device cells use separate channels, preserving script timing and statement order. Waiting routes fill in device cells as labels match, and routes beyond available capacity wait for a channel to open.

A label can bind several devices. Each receives its own channel cell. `INPUT 64 … FROM label` limits all matching sources to a combined 64 per trigger. `FROM EACH label` gives each source a limit of 64. A stock check in `IF … HAS` still needs a label that identifies one device.

Routes inside an `EVERY … END` block share its interval or redstone trigger. `FORGET` clears the active inputs, and `FORGET label` clears only the named input. Another `INPUT` adds a source. Each `OUTPUT` can read the active sources of its resource type. On a trigger, these outputs run in script order. Keep the original script for routes that depend on this input scope and order. The panel cannot reconstruct these scripts on export yet.

The linked route and cell tooltip show whether a port filters resources. If the script omits a filter, the marks stay empty and the port accepts any resource of its type. Routes that use the main network show whether they extract from or insert into the entire ME inventory.

### Units and resource filters

A channel saves its default unit. Newly configured cells inherit it. Save Channel Interval sets the number of ticks between complete transfer attempts. An imported route can retain its own interval. Pulse-triggered routes wait for external redstone.

Item and fluid ports have five filter groups. Drag resources into their mark slots or enter a resource ID or #tag in a white-labeled field. The slot previews the matching resources. Use the black-labeled fields to exclude resource tags. Cells with several configured resources rotate their icons. A red outline indicates a blocked insertion. An orange outline indicates a blocked extraction.

Multiple selectors of the same resource type on an SFM line fill separate filter groups. Each ME filter group has its own optional transfer maximum per cycle. A blank field allows all matching stock. If several groups match the same resource, the first group supplies its limit. A previous whole-port maximum can be cleared on that port.

MekMM shell ports use the controller icon. Transfers use the exact shell position and contact face. Check the dedicated item, fluid and FE ports. Hover over the device to distinguish a dispatcher ownership conflict from a capability that is absent on the selected face.
