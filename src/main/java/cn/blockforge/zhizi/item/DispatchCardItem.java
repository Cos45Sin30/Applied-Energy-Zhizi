package cn.blockforge.zhizi.item;

import cn.blockforge.zhizi.logic.AeKeyJsonCodec;
import cn.blockforge.zhizi.logic.JsonProgramCodec;
import cn.blockforge.zhizi.logic.Program;
import cn.blockforge.zhizi.management.ManagementCommandCodec;
import cn.blockforge.zhizi.registry.ZhiziRegistries;
import com.google.gson.JsonParser;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;

public final class DispatchCardItem extends Item {
    public static final int MAX_LENGTH = 12_000;

    public record Content(UUID id, Program.Variable variable, Program.Rule rule) {
        public Content {
            if (id == null || (variable == null) == (rule == null)
                || variable != null && !id.equals(variable.id())
                || rule != null && (!id.equals(rule.id()) || !rule.actions().isEmpty())) {
                throw new IllegalArgumentException("INVALID_CARD");
            }
        }
        public String name() { return variable != null ? variable.name() : rule.name(); }
    }

    public DispatchCardItem(Properties properties) { super(properties.stacksTo(1)); }

    public static ItemStack create(Content content, HolderLookup.Provider registries) {
        var codec = new ManagementCommandCodec(new JsonProgramCodec(new AeKeyJsonCodec(registries)));
        var json = content.variable() != null ? codec.encodeVariable(content.variable()) : codec.encodeRule(content.rule());
        String payload = json.toString();
        if (payload.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > MAX_LENGTH)
            throw new IllegalArgumentException("CARD_TOO_LARGE");
        var tag = new CompoundTag();
        tag.putInt("version", 1);
        tag.store("id", net.minecraft.core.UUIDUtil.CODEC, content.id());
        tag.putString("name", content.name());
        tag.putBoolean("variable", content.variable() != null);
        tag.putString("program", payload);
        var stack = new ItemStack(ZhiziRegistries.DISPATCH_CARD.get());
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        return stack;
    }

    public static UUID id(ItemStack stack) {
        var tag = data(stack);
        return tag != null && tag.read("id", net.minecraft.core.UUIDUtil.CODEC).isPresent() ? tag.read("id", net.minecraft.core.UUIDUtil.CODEC).orElseThrow() : null;
    }

    private static CompoundTag data(ItemStack stack) {
        if (!(stack.getItem() instanceof DispatchCardItem)) return null;
        var tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        return tag.getIntOr("version", 0) == 1 ? tag : null;
    }

    public static Content read(ItemStack stack, HolderLookup.Provider registries) {
        var tag = data(stack);
        if (tag == null || !tag.read("id", net.minecraft.core.UUIDUtil.CODEC).isPresent()) return null;
        String payload = tag.getStringOr("program", "");
        if (payload.length() > MAX_LENGTH || payload.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > MAX_LENGTH) return null;
        try {
            var json = JsonParser.parseString(payload).getAsJsonObject();
            var codec = new ManagementCommandCodec(new JsonProgramCodec(new AeKeyJsonCodec(registries)));
            return tag.getBooleanOr("variable", false)
                ? new Content(tag.read("id", net.minecraft.core.UUIDUtil.CODEC).orElseThrow(), codec.variable(json), null)
                : new Content(tag.read("id", net.minecraft.core.UUIDUtil.CODEC).orElseThrow(), null, codec.rule(json));
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, net.minecraft.world.item.component.TooltipDisplay display, java.util.function.Consumer<Component> tooltip, TooltipFlag flag) {
        var tag = data(stack);
        if (tag == null) return;
        tooltip.accept(Component.literal(tag.getStringOr("name", "")));
        var content = read(stack, context.registries());
        if (content == null) return;
        if (content.variable() != null) {
            var variable = content.variable();
            tooltip.accept(Component.translatable("item.zhizi.dispatch_card.variable",
                Component.translatable("gui.zhizi.c7.type." + variable.type().name().toLowerCase(java.util.Locale.ROOT))));
            tooltip.accept(describe(variable.definition(), 0));
        } else {
            tooltip.accept(Component.translatable("item.zhizi.dispatch_card.rule"));
            tooltip.accept(describe(content.rule().condition(), 0));
        }
    }

    private static Component describe(Program.Expression expression, int depth) {
        if (depth >= 3) return Component.literal("…");
        return switch (expression) {
            case Program.Literal value -> Component.literal(value.value() instanceof appeng.api.stacks.AEKey key
                ? key.getDisplayName().getString() : String.valueOf(value.value()));
            case Program.Read read -> Component.translatable("item.zhizi.dispatch_card.read",
                read.selector().startsWith(cn.blockforge.zhizi.compat.sfm.SfmChannels.STOCK_SELECTOR)
                    ? read.selector().substring(cn.blockforge.zhizi.compat.sfm.SfmChannels.STOCK_SELECTOR.length()) : read.selector(),
                Component.translatable("gui.zhizi.c7.type." + read.type().name().toLowerCase(java.util.Locale.ROOT)));
            case Program.Reference reference -> Component.translatable("item.zhizi.dispatch_card.reference",
                reference.variableId().toString().substring(0, 8));
            case Program.Operation operation -> {
                var text = Component.literal(operation.operator().name() + "(");
                for (int i = 0; i < operation.arguments().size(); i++) {
                    if (i != 0) text.append(", ");
                    text.append(describe(operation.arguments().get(i), depth + 1));
                }
                yield text.append(")");
            }
        };
    }
}
