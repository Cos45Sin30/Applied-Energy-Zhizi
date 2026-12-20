---
navigation:
  parent: passive-dispatch/index.md
  title: Wireless Setup and Troubleshooting
  icon: zhizi:dispatch_panel_part
  position: 80
---

# Wireless Setup and Troubleshooting

A device icon appears but nothing moves? Follow these checks. Recognition alone does not prove a transfer.

## 1 · Check the network

![A wiring setup, B diagnostics](zhizi:passive-dispatch/tutorial/diagnostics.png)

Open **Management**. Check the selected dispatcher, main network, subnet power, then separation between the two networks. After removing an incorrect bridge, allow the grid to stabilize.

## 2 · Check the cells

![A destination barrel, B insertion mode, C redstone dispatch off](zhizi:passive-dispatch/tutorial/insert.png)

Use an extraction and insertion cell in the same channel; enable the channel and program. Hover blocked cells: **red** means insertion failed, **orange** means extraction failed. Check actual machine ports, filters, free capacity, retained stock, cards, and redstone.

Red boxes marked A, B, or C are tutorial annotations. Hover over an in-game warning to see the actual fault.

## 3 · Pair wireless endpoints

![Keep main and subnet independent; remote devices belong on the subnet](zhizi:passive-dispatch/tutorial/network.png)

ExtendedAE Plus transceivers pair a **master and slave on the same frequency**. Connect the dispatcher's subnet side to the master and remote interface cables to the slave. Use different frequencies for main and subnet. Connectors and hubs must preserve the same separation.

**Prove it:** Add a few items or FE at the source and observe an actual increase at the destination. Icons, names, and coordinates alone are insufficient.

## 4 · Locate and recover

![B shows device icons. Double-click one to locate the device.](zhizi:passive-dispatch/tutorial/matrix.png)

Double-click an icon for coordinates and target highlighting. Use **Resources and Recovery** for pending resources, verifying the recovery destination before changing the route.
