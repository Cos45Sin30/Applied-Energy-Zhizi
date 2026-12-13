package cn.blockforge.zhizi.mixin;

import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.capabilities.BlockCapability;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Applied Botanics alpha.3 can request these capabilities before Botania's registration event. */
@Pseudo
@Mixin(targets = "vazkii.botania.api.BotaniaForgeCapabilities", remap = false)
abstract class BotaniaCapabilityOrderMixin {
    @Inject(method = "getBlockApiLookupById(Lvazkii/botania/api/capability/BlockApiWithContext;)Lnet/neoforged/neoforge/capabilities/BlockCapability;",
        at = @At("RETURN"), cancellable = true, require = 0)
    private static void zhizi$earlyManaReceiver(@Coerce Object lookup, CallbackInfoReturnable<BlockCapability<?, ?>> callback) {
        zhizi$resolveEarly(lookup, callback, "mana_receiver", "vazkii.botania.api.mana.ManaReceiver", Direction.class);
    }

    @Inject(method = "getBlockApiLookupById(Lvazkii/botania/api/capability/BlockApiNoContext;)Lnet/neoforged/neoforge/capabilities/BlockCapability;",
        at = @At("RETURN"), cancellable = true, require = 0)
    private static void zhizi$earlySparkAttachable(@Coerce Object lookup, CallbackInfoReturnable<BlockCapability<?, ?>> callback) {
        zhizi$resolveEarly(lookup, callback, "spark_attachable", "vazkii.botania.api.mana.spark.SparkAttachable", Void.class);
    }

    @Unique
    private static <C> void zhizi$resolveEarly(Object lookup, CallbackInfoReturnable<BlockCapability<?, ?>> callback,
            String path, String interfaceName, Class<C> context) {
        if (lookup == null || callback.getReturnValue() != null
                || !zhizi$hasVersion("appbot", "1.6.0-alpha.3") || !zhizi$hasVersion("botania", "454-SNAPSHOT")) return;
        try {
            var capabilityType = Class.forName(interfaceName, false, lookup.getClass().getClassLoader());
            if (capabilityType.getField("LOOKUP").get(null) != lookup) return;
            // NeoForge canonicalizes the capability by ID and types. Botania can register its providers later.
            callback.setReturnValue(BlockCapability.create(ResourceLocation.fromNamespaceAndPath("botania", path),
                capabilityType, context));
        } catch (ReflectiveOperationException | LinkageError incompatible) {
            // A different API should keep Botania's normal lookup result.
        }
    }

    @Unique
    private static boolean zhizi$hasVersion(String mod, String version) {
        return ModList.get().getModContainerById(mod)
            .map(container -> version.equals(container.getModInfo().getVersion().toString())).orElse(false);
    }
}
