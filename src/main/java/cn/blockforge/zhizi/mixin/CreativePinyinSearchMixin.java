package cn.blockforge.zhizi.mixin;

import cn.blockforge.zhizi.client.PinyinItemSearch;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import java.util.function.Function;
import java.util.stream.Stream;
import net.minecraft.client.multiplayer.SessionSearchTrees;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(SessionSearchTrees.class)
abstract class CreativePinyinSearchMixin {
    @WrapOperation(method = "getTooltipLines", at = @At(value = "INVOKE",
        target = "Ljava/util/stream/Stream;flatMap(Ljava/util/function/Function;)Ljava/util/stream/Stream;"))
    private static Stream<Component> zhizi$indexPinyin(Stream<ItemStack> items,
            Function<ItemStack, Stream<Component>> originalLines, Operation<Stream<Component>> original,
            @Local(argsOnly = true) TooltipFlag flag) {
        if (!flag.isCreative()) return original.call(items, originalLines);
        return original.call(items, (Function<ItemStack, Stream<Component>>) stack -> {
            var aliases = PinyinItemSearch.itemAliases(stack).stream();
            return Stream.concat(originalLines.apply(stack), aliases.map(Component::literal));
        });
    }
}
