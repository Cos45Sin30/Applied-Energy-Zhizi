package cn.blockforge.zhizi.item;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import cn.blockforge.zhizi.logic.AeKeyJsonCodec;
import cn.blockforge.zhizi.logic.JsonProgramCodec;
import cn.blockforge.zhizi.logic.LogicValues;
import cn.blockforge.zhizi.logic.Program;
import cn.blockforge.zhizi.logic.ValueType;
import cn.blockforge.zhizi.management.ManagementCommandCodec;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.ByteTag;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.LongTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.neoforged.neoforge.fluids.FluidStack;

@net.neoforged.fml.common.EventBusSubscriber(modid = "zhizi")
public final class DispatchCardItem extends Item {
    public static final int MAX_LENGTH = 12_000;
    private static final Identifier INTEGRATED_DYNAMICS_VARIABLE = Identifier.parse("integrateddynamics:variable");
    private static final Identifier VARIABLE_FACADE = Identifier.parse("integrateddynamics:variable_facade");
    private static final String PROGRAM_KEY = "zhizi_program";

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
        return create(content, integratedDynamicsCard(), registries);
    }

    public static ItemStack create(Content content, ItemStack base, HolderLookup.Provider registries) {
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
        var stack = isIntegratedDynamicsCard(base) ? base.copyWithCount(1) : integratedDynamicsCard();
        if (stack.isEmpty()) stack = new ItemStack(Items.PAPER);
        var existing = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        existing.put(PROGRAM_KEY, tag);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(existing));
        return stack;
    }

    public static UUID id(ItemStack stack) {
        var program = data(stack);
        if (program != null) return program.read("id", net.minecraft.core.UUIDUtil.CODEC).orElse(null);
        var facade = constantFacade(stack);
        return facade == null ? null : namedId("integrateddynamics:variable/" + facade.getIntOr("_id", -1));
    }

    private static CompoundTag data(ItemStack stack) {
        if (stack.isEmpty() || !(stack.getItem() instanceof DispatchCardItem)
            && !isIntegratedDynamicsCard(stack) && !stack.is(Items.PAPER)) return null;
        var custom = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        var tag = custom.contains(PROGRAM_KEY) ? custom.getCompoundOrEmpty(PROGRAM_KEY)
            : stack.getItem() instanceof DispatchCardItem ? custom : null;
        return tag != null && tag.getIntOr("version", -1) == 1 ? tag : null;
    }

    public static boolean isIntegratedDynamicsCard(ItemStack stack) {
        return !stack.isEmpty() && INTEGRATED_DYNAMICS_VARIABLE.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()));
    }

    public static boolean isCard(ItemStack stack) {
        return isIntegratedDynamicsCard(stack) || data(stack) != null;
    }

    public static boolean canEncode(ItemStack stack) {
        return isIntegratedDynamicsCard(stack) && nativeFacade(stack) == null && data(stack) == null;
    }

    private static ItemStack integratedDynamicsCard() {
        return BuiltInRegistries.ITEM.containsKey(INTEGRATED_DYNAMICS_VARIABLE)
            ? new ItemStack(BuiltInRegistries.ITEM.getValue(INTEGRATED_DYNAMICS_VARIABLE)) : ItemStack.EMPTY;
    }

    public static ItemStack migrateLegacyCard(ItemStack stack) {
        if (!(stack.getItem() instanceof DispatchCardItem) || !BuiltInRegistries.ITEM.containsKey(INTEGRATED_DYNAMICS_VARIABLE))
            return stack;
        var program = data(stack);
        if (program == null) return stack;
        var replacement = integratedDynamicsCard();
        var custom = new CompoundTag();
        custom.put(PROGRAM_KEY, program);
        replacement.set(DataComponents.CUSTOM_DATA, CustomData.of(custom));
        return replacement;
    }

    private static CompoundTag nativeFacade(ItemStack stack) {
        if (!isIntegratedDynamicsCard(stack)) return null;
        var type = BuiltInRegistries.DATA_COMPONENT_TYPE.getValue(VARIABLE_FACADE);
        return type != null && stack.get(type) instanceof CompoundTag tag ? tag : null;
    }

    private static CompoundTag constantFacade(ItemStack stack) {
        var tag = nativeFacade(stack);
        return tag != null && "integrateddynamics:valuetype".equals(tag.getStringOr("_type", ""))
            && tag.getIntOr("_id", -1) >= 0 ? tag : null;
    }

    public static Content read(ItemStack stack, HolderLookup.Provider registries) {
        var tag = data(stack);
        if (tag != null) {
            var cardId = tag.read("id", net.minecraft.core.UUIDUtil.CODEC).orElse(null);
            if (cardId == null) return null;
            String payload = tag.getStringOr("program", "");
            if (payload.length() > MAX_LENGTH || payload.getBytes(StandardCharsets.UTF_8).length > MAX_LENGTH) return null;
            try {
                var json = JsonParser.parseString(payload).getAsJsonObject();
                var codec = new ManagementCommandCodec(new JsonProgramCodec(new AeKeyJsonCodec(registries)));
                return tag.getBooleanOr("variable", false)
                    ? new Content(cardId, codec.variable(json), null)
                    : new Content(cardId, null, codec.rule(json));
            } catch (RuntimeException invalid) {
                return null;
            }
        }
        return readIntegratedDynamicsConstant(stack, registries);
    }

    private static Content readIntegratedDynamicsConstant(ItemStack stack, HolderLookup.Provider registries) {
        var facade = constantFacade(stack);
        if (facade == null) return null;
        var value = facade.getCompoundOrEmpty("value").get("v");
        UUID id = id(stack);
        UUID expressionId = namedId(id + "/literal");
        try {
            String type = facade.getStringOr("typeName", "");
            Program.Literal literal = switch (value) {
                case ByteTag flag when type.equals("integrateddynamics:boolean") ->
                    new Program.Literal(expressionId, ValueType.BOOL, flag.asBoolean().orElseThrow());
                case IntTag integer when type.equals("integrateddynamics:integer") ->
                    new Program.Literal(expressionId, ValueType.INT64, integer.asLong().orElseThrow());
                case LongTag integer when type.equals("integrateddynamics:long") ->
                    new Program.Literal(expressionId, ValueType.INT64, integer.asLong().orElseThrow());
                case DoubleTag decimal when type.equals("integrateddynamics:double") ->
                    new Program.Literal(expressionId, ValueType.DECIMAL, decimal.asDouble().orElseThrow());
                case StringTag string when type.equals("integrateddynamics:string") ->
                    new Program.Literal(expressionId, ValueType.STRING, string.asString().orElseThrow());
                case CompoundTag item when type.equals("integrateddynamics:itemstack") ->
                    new Program.Literal(expressionId, ValueType.ITEM_KEY, AEItemKey.of(cn.blockforge.zhizi.persistence.CompoundTags.loadItem(registries, item.getCompoundOrEmpty("stack"))));
                case CompoundTag fluid when type.equals("integrateddynamics:fluidstack") ->
                    new Program.Literal(expressionId, ValueType.FLUID_KEY, FluidStack.OPTIONAL_CODEC
                        .parse(registries.createSerializationContext(NbtOps.INSTANCE), fluid).result()
                        .filter(stackValue -> !stackValue.isEmpty()).map(AEFluidKey::of).orElse(null));
                case null, default -> null;
            };
            if (literal == null || !LogicValues.valid(literal.type(), literal.value())) return null;
            return new Content(id, new Program.Variable(id, "ID " + facade.getIntOr("_id", -1), literal.type(), literal), null);
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    private static UUID namedId(String key) {
        return UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8));
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, net.minecraft.world.item.component.TooltipDisplay display,
            java.util.function.Consumer<Component> tooltip, TooltipFlag flag) {
        appendProgramTooltip(stack, context.registries(), tooltip);
    }

    public static void appendProgramTooltip(ItemStack stack, HolderLookup.Provider registries,
            java.util.function.Consumer<Component> tooltip) {
        var tag = data(stack);
        if (tag == null) return;
        tooltip.accept(Component.literal(tag.getStringOr("name", "")));
        if (registries == null) return;
        var content = read(stack, registries);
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

    @net.neoforged.bus.api.SubscribeEvent
    public static void addExternalCardTooltip(net.neoforged.neoforge.event.entity.player.ItemTooltipEvent event) {
        var stack = event.getItemStack();
        if (!(stack.getItem() instanceof DispatchCardItem))
            appendProgramTooltip(stack, event.getContext().registries(), event.getToolTip()::add);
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
