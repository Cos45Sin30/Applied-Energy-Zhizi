package cn.blockforge.zhizi.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

@Pseudo
@Mixin(targets = "net.neoforged.neoforge.client.gui.ModListScreen", remap = false)
abstract class ModListScreenMixin {
}
