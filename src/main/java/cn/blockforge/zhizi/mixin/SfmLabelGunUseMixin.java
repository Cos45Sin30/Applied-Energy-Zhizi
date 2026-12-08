package cn.blockforge.zhizi.mixin;

import cn.blockforge.zhizi.compat.sfm.SfmLabels;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "ca.teamdman.sfm.common.net.ServerboundLabelGunUsePacket$Daddy", remap = false)
abstract class SfmLabelGunUseMixin {
    @Unique private static final ThreadLocal<net.minecraft.world.item.ItemStack> zhizi$before = new ThreadLocal<>();

    @Inject(method = "handle(Lca/teamdman/sfm/common/net/ServerboundLabelGunUsePacket;Lca/teamdman/sfm/common/net/SFMPacketHandlingContext;)V",
        at = @At("HEAD"), require = 0)
    private void zhizi$captureLabels(@Coerce Object packet, @Coerce Object context, CallbackInfo callback) {
        zhizi$before.set(SfmLabels.captureGun(packet, context));
    }

    @Inject(method = "handle(Lca/teamdman/sfm/common/net/ServerboundLabelGunUsePacket;Lca/teamdman/sfm/common/net/SFMPacketHandlingContext;)V",
        at = @At("RETURN"), require = 0)
    private void zhizi$syncPrimaryContact(@Coerce Object packet, @Coerce Object context, CallbackInfo callback) {
        var before = zhizi$before.get();
        zhizi$before.remove();
        SfmLabels.syncNativeGun(packet, context, before);
    }
}
