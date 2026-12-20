---
navigation:
  parent: passive-dispatch/index.md
  title: Versions and Integrations
  icon: zhizi:dispatch_panel_part
  position: 40
---

# Versions and Integrations

Install the Zhizi and GuideME builds matching your Minecraft version. Start with the basic wiring, item, fluid, FE, redstone, and logic tutorials.

This project builds only for Minecraft 1.21.1. A separate worktree contains sources and build configurations for 26.1.2, 26.2 and 26.3. Each target still needs verification, and new 26.x releases remain on hold. The 26.x features below describe historical releases.

## 1.21.1

Zhizi 1.21.1.1 uses Java 21 and AE2 19.2.20; it supports NeoForge 21.1.169 and later 21.1.x patches. SFM scripts and the Label Gun require SFM; AEZZ is not the primary workflow for this branch. Integrated Dynamics enables variable cards. Chemical access depends on Mekanism; main-network chemicals also require Applied Mekanistics. See [resource settings](resource-settings.md) for Source and mana.

## Historical 26.1, 26.2, and 26.3 releases

The historical builds used Java 25 and matching NeoForge, AE2, and GuideME builds. These branches provided built-in conversion of supported SFM scripts and device labels. Integrated Dynamics was optional and enabled variable cards when present. Without SFM, users could use AEZZ. SFM was still required for external Label Gun interactions.

The historical builds included Source and mana adapters. Check the compatible mod and API versions for the target game. A channel icon alone does not prove a working transfer. Chemical routing was unavailable.

| Target | Zhizi series | Status and notes |
| --- | --- | --- |
| Minecraft 1.21.1 | 1.21.1.1 | Current source target; Java 21 and NeoForge 21.1.x |
| Minecraft 26.1 | 26.1.x | Historical packages available. Separate sources await verification. New releases on hold. |
| Minecraft 26.2 | 26.2.x | Historical packages available. Separate sources await verification. New releases on hold. |
| Minecraft 26.3 | 26.3.x | Historical packages available. Separate sources await verification. New releases on hold. |

Back up a world before a major Minecraft upgrade; existing-world migration requires separate verification.
