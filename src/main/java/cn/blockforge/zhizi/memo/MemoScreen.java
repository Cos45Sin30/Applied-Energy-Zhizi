package cn.blockforge.zhizi.memo;

import cn.blockforge.zhizi.client.screen.ZhiziPanelTheme;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.network.PacketDistributor;

public final class MemoScreen extends Screen {
    private static final int BODY_LIMIT = 240;
    private static List<MemoBook.Entry> hud = List.of();
    private static MemoBook.Appearance appearance = new MemoBook.Appearance(85, 0xffffff);

    private final MemoBook.View view;
    private final List<MemoBook.Entry> entries;
    private final CompoundTag data;
    private int selection = -1;
    private int scroll;
    private int x, y, panelWidth, panelHeight, formX;
    private boolean listView;
    private EditBox heading, amount, opacity, color;
    private MultiLineEditBox contents;
    private MemoBook.Timer timer;
    private MemoBook.Audience sound, notice;
    private MemoBook.Ring ring;
    private String icon = "minecraft:paper";
    private int dragging = -1;
    private int inventoryRow;
    private boolean restart;

    private MemoScreen(MemoBook.View view, List<MemoBook.Entry> entries, CompoundTag data) {
        super(label(view == MemoBook.View.BUBBLE ? "bubble" : "name"));
        this.view = view;
        this.entries = entries;
        this.data = data;
        if (view == MemoBook.View.BUBBLE && !entries.isEmpty()) selection = 0;
        if (view == MemoBook.View.QUICK) icon = data.getString("suggestedIcon");
    }

    public static void receive(CompoundTag state) {
        var view = MemoBook.choice(MemoBook.View.class, state.getString("view"), MemoBook.View.HUD);
        var rows = new ArrayList<MemoBook.Entry>();
        for (var row : state.getList("entries", Tag.TAG_COMPOUND)) rows.add(MemoBook.decode((CompoundTag) row));
        appearance = MemoBook.appearance(state.getCompound("appearance"));
        if (view == MemoBook.View.HUD) hud = List.copyOf(rows);
        else Minecraft.getInstance().setScreen(new MemoScreen(view, List.copyOf(rows), state));
    }

    public static void clearHud() { hud = List.of(); }

    public static void renderHud(RenderGuiEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null || mc.options.hideGui || hud.isEmpty()) return;
        var graphics = event.getGuiGraphics();
        int limit = Math.min(hud.size(), Math.max(1, (graphics.guiHeight() - 100) / 23));
        int top = graphics.guiHeight() / 2 - limit * 11;
        int width = Math.min(180, graphics.guiWidth() / 3);
        int alpha = 255 * appearance.opacity() / 100;
        for (int i = 0; i < limit; i++) {
            var note = hud.get(i);
            int row = top + i * 23;
            graphics.renderItem(stack(note.icon()), 8, row + 2);
            int textColor = alpha << 24 | appearance.color();
            graphics.drawString(mc.font, mc.font.plainSubstrByWidth(MemoBook.title(note).getString(), width - 24), 27, row + 2, textColor);
            String preview = note.body().lines().findFirst().orElse("");
            graphics.drawString(mc.font, mc.font.plainSubstrByWidth(preview, width - 24), 27, row + 12, textColor);
        }
    }

    @Override protected void init() {
        panelWidth = Math.min(width - 16, 346);
        panelHeight = Math.min(height - 14, view == MemoBook.View.BUBBLE ? 210 : 248);
        x = (width - panelWidth) / 2;
        y = (height - panelHeight) / 2;
        rebuild();
    }

    private void rebuild() {
        clearWidgets();
        restart = false;
        var entry = selected();
        listView = view == MemoBook.View.BOOK || view == MemoBook.View.ATTACH;
        int leftWidth = listView ? Math.min(104, panelWidth / 3) : 0;
        formX = x + 8 + leftWidth;
        int right = x + panelWidth - 8;
        int formWidth = right - formX;
        if (listView) {
            int visible = visibleRows();
            for (int i = scroll; i < Math.min(entries.size(), scroll + visible); i++) {
                int index = i;
                var row = entries.get(i);
                String text = (row.anchor() != null ? "↗ " : "") + MemoBook.title(row).getString();
                var button = panelButton(Component.literal(font.plainSubstrByWidth(text, leftWidth - 28)), () -> {
                    selection = index;
                    rebuild();
                }, x + 26, y + 25 + (i - scroll) * 19, leftWidth - 23);
                button.setTooltip(Tooltip.create(MemoBook.title(row)));
                button.active = i != selection && (view != MemoBook.View.ATTACH || row.anchor() == null);
                addRenderableWidget(button);
            }
        }
        if (view == MemoBook.View.ATTACH) {
            var button = action("attach", formX, y + 52, formWidth, () -> send(MemoBook.Action.ATTACH));
            button.active = entry != null && entry.anchor() == null;
            return;
        }
        if (entry != null) icon = entry.icon();
        else if (view == MemoBook.View.BOOK) icon = "minecraft:paper";
        heading = text("title", formX + 22, y + 25, formWidth - 22, 72, entry == null ? "" : entry.title());
        heading.setHint(MemoBook.title("", icon));
        heading.setTooltip(Tooltip.create(label("title")));
        contents = new MultiLineEditBox(font, formX, y + 47, formWidth - 8, Math.max(12, panelHeight - 174),
            label("body"), label("body")) {
            @Override protected void renderBackground(GuiGraphics graphics) {
                graphics.fill(getX(), getY(), getX() + getWidth(), getY() + getHeight(), 0xFF29383D);
                graphics.renderOutline(getX(), getY(), getWidth(), getHeight(), isFocused() ? 0xFF65B4A0 : ZhiziPanelTheme.GREEN);
            }

            @Override protected void renderDecorations(GuiGraphics graphics) {
                if (!scrollbarVisible()) return;
                int trackX = getX() + getWidth();
                int thumb = Math.clamp(getHeight() * getHeight() / Math.max(1, getInnerHeight()), 8, getHeight());
                int top = getY() + (int) (scrollAmount() * (getHeight() - thumb) / Math.max(1, getMaxScrollAmount()));
                ZhiziPanelTheme.scrollbar(graphics, trackX, getY(), 8, getHeight());
                graphics.fill(trackX + 1, top, trackX + 7, top + thumb, ZhiziPanelTheme.GREEN);
                graphics.fill(trackX + 2, top + 1, trackX + 6, top + thumb - 1, 0xFFD9DCE6);
            }
        };
        contents.setCharacterLimit(BODY_LIMIT);
        contents.setValue(entry == null ? "" : entry.body());
        addRenderableWidget(contents);
        int timers = contents.getY() + contents.getHeight() + 13;
        timer = entry == null ? MemoBook.Timer.NONE : entry.timer();
        cycle("timer", MemoBook.Timer.values(), () -> timer, value -> timer = value, formX, timers, formWidth - 52);
        amount = text("amount", right - 48, timers, 48, 7, String.valueOf(entry == null ? 1 : entry.amount()));
        amount.setFilter(value -> value.matches("[0-9]{0,7}"));
        amount.setTooltip(Tooltip.create(label("amount_help")));
        int half = (formWidth - 3) / 2;
        sound = entry == null ? MemoBook.Audience.OFF : entry.sound();
        notice = entry == null ? MemoBook.Audience.SELF : entry.notice();
        ring = entry == null ? MemoBook.Ring.BELL : entry.ring();
        cycle("sound", MemoBook.Audience.values(), () -> sound, value -> sound = value, formX, timers + 20, half);
        cycle("notice", MemoBook.Audience.values(), () -> notice, value -> notice = value,
            formX + half + 3, timers + 20, formWidth - half - 3);
        cycle("ring", MemoBook.Ring.values(), () -> ring, value -> ring = value, formX, timers + 40, half);
        action("restart", formX + half + 3, timers + 40, formWidth - half - 3, () -> {
            restart = true;
            send(MemoBook.Action.SAVE);
        });
        int footer = y + panelHeight - 23;
        action("save", right - 48, footer, 48, () -> send(MemoBook.Action.SAVE));
        if (view == MemoBook.View.BUBBLE && entry != null && entry.owner().equals(minecraft.player.getUUID()))
            action("detach", formX, footer, 60, () -> send(MemoBook.Action.DETACH));
        if (view == MemoBook.View.BOOK) {
            action("new", x + 7, footer, 36, () -> { selection = -1; rebuild(); });
            if (entry != null && entry.anchor() == null)
                action("delete", x + 46, footer, 36, () -> send(MemoBook.Action.DELETE));
            opacity = text("opacity", formX, footer, 28, 3, Integer.toString(appearance.opacity()));
            opacity.setFilter(value -> value.matches("[0-9]{0,3}"));
            opacity.setTooltip(Tooltip.create(label("opacity")));
            color = text("color", formX + 31, footer, 45, 6, String.format("%06X", appearance.color()));
            color.setFilter(value -> value.matches("[0-9A-Fa-f]{0,6}"));
            color.setTooltip(Tooltip.create(label("color")));
            action("hud", formX + 79, footer, formWidth - 130, () -> send(MemoBook.Action.APPEARANCE));
        }
        if (view != MemoBook.View.BUBBLE && entry != null && entry.anchor() != null) {
            for (var child : children()) {
                if (child instanceof net.minecraft.client.gui.components.AbstractWidget widget
                    && widget.getX() >= formX && widget.getY() < footer) widget.active = false;
            }
        }
    }

    private int visibleRows() { return Math.max(1, (panelHeight - 52) / 19); }
    private MemoBook.Entry selected() { return selection < 0 ? null : entries.get(selection); }
    private static Component label(String key) { return Component.translatable("memo.zhizi." + key); }

    private EditBox text(String key, int left, int top, int size, int limit, String value) {
        var field = new EditBox(font, left + 4, top + 5, Math.max(1, size - 8), 10, label(key));
        field.setBordered(false);
        field.setTextColor(0x263138);
        field.setTextColorUneditable(0x5A646D);
        field.setMaxLength(limit);
        field.setValue(value);
        return addRenderableWidget(field);
    }

    private Button action(String key, int left, int top, int width, Runnable run) {
        return addRenderableWidget(panelButton(label(key), run, left, top, width));
    }

    private Button panelButton(Component text, Runnable run, int left, int top, int width) {
        return panelButton(text, button -> run.run(), left, top, width);
    }

    private Button panelButton(Component text, Button.OnPress press, int left, int top, int width) {
        return new Button(left, top, Math.max(1, width), 18, text, press, narration -> narration.get()) {
            @Override protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float tick) {
                var x = getX();
                var y = getY();
                graphics.fill(x, y, x + getWidth(), y + getHeight(), ZhiziPanelTheme.GREEN);
                graphics.fill(x + 1, y + 1, x + getWidth() - 1, y + getHeight() - 1,
                    !active ? 0xFFA5ABB6 : isHoveredOrFocused() ? 0xFFE0F5EE : 0xFFD7DBE4);
                var caption = font.plainSubstrByWidth(getMessage().getString(), Math.max(1, getWidth() - 6));
                graphics.drawString(font, caption, x + (getWidth() - font.width(caption)) / 2, y + 5, 0xFF30343C, false);
            }
        };
    }

    private <E extends Enum<E>> void cycle(String key, E[] values, java.util.function.Supplier<E> current,
            java.util.function.Consumer<E> update, int left, int top, int width) {
        var button = panelButton(cycleLabel(key, current.get()), pressed -> {
            int step = hasShiftDown() ? -1 : 1;
            var next = values[Math.floorMod(current.get().ordinal() + step, values.length)];
            update.accept(next);
            pressed.setMessage(cycleLabel(key, next));
        }, left, top, width);
        addRenderableWidget(button);
    }

    private static Component cycleLabel(String key, Enum<?> value) {
        return Component.translatable("options.generic_value", label(key), label(value.name().toLowerCase(Locale.ROOT)));
    }

    private void send(MemoBook.Action action) {
        var row = selected();
        if (row != null && row.anchor() != null && view != MemoBook.View.BUBBLE && action != MemoBook.Action.APPEARANCE) return;
        var tag = new CompoundTag();
        tag.putString("action", action.name());
        if (row != null) tag.putUUID("id", row.id());
        if (action == MemoBook.Action.SAVE) {
            tag.putString("icon", icon);
            tag.putString("title", heading.getValue());
            tag.putString("body", contents.getValue());
            tag.putString("timer", timer.name());
            tag.putInt("amount", number(amount.getValue(), 10, 1));
            tag.putString("sound", sound.name());
            tag.putString("notice", notice.name());
            tag.putString("ring", ring.name());
            tag.putBoolean("restart", restart);
        }
        if (action == MemoBook.Action.APPEARANCE) {
            tag.putInt("opacity", number(opacity.getValue(), 10, 85));
            tag.putInt("color", number(color.getValue(), 16, 0xffffff));
        }
        PacketDistributor.sendToServer(new MemoPackets.Edit(tag));
        onClose();
    }

    private static int number(String value, int radix, int fallback) {
        return value.isEmpty() ? fallback : Integer.parseInt(value, radix);
    }

    public Rect2i iconArea() { return new Rect2i(formX, y + 25, 18, 18); }
    public Rect2i panelArea() { return new Rect2i(x, y, panelWidth, panelHeight); }

    public boolean canSetIcon() {
        return view != MemoBook.View.ATTACH && (selected() == null || selected().anchor() == null || view == MemoBook.View.BUBBLE);
    }

    public void setIcon(ItemStack stack) {
        if (canSetIcon() && !stack.isEmpty()) {
            icon = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
            heading.setHint(MemoBook.title("", icon));
        }
    }

    private static ItemStack stack(String id) {
        var key = ResourceLocation.tryParse(id);
        return key == null ? ItemStack.EMPTY : new ItemStack(BuiltInRegistries.ITEM.get(key));
    }

    @Override public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        if (canSetIcon() && mouseY >= hotbarY() && mouseY < hotbarY() + 18
            && mouseX >= formX && mouseX < formX + inventoryColumns() * 18) {
            inventoryRow = Math.floorMod(inventoryRow + (int) Math.signum(-vertical), 4);
            return true;
        }
        if ((view == MemoBook.View.BOOK || view == MemoBook.View.ATTACH) && mouseX >= x && mouseX < formX - 3) {
            scroll = Math.clamp(scroll - (int) Math.signum(vertical), 0, Math.max(0, entries.size() - visibleRows()));
            rebuild();
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontal, vertical);
    }

    private int hotbarY() { return y + panelHeight - 45; }
    private int inventoryColumns() { return Math.min(9, (x + panelWidth - 8 - formX) / 18); }

    @Override public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int slot = (int) (mouseX - formX) / 18;
        if (button == 0 && canSetIcon() && mouseY >= hotbarY() && mouseY < hotbarY() + 18
            && mouseX >= formX && mouseX < formX + inventoryColumns() * 18 && slot >= 0 && slot < inventoryColumns()) {
            dragging = inventoryRow * 9 + slot;
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (dragging >= 0 && button == 0) {
            var area = iconArea();
            if (area.contains((int) mouseX, (int) mouseY)) setIcon(minecraft.player.getInventory().getItem(dragging));
            dragging = -1;
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        ZhiziPanelTheme.frame(graphics, x, y, panelWidth, panelHeight);
        graphics.fill(x + 3, y + 3, x + panelWidth - 3, y + 20, 0xff283634);
        graphics.drawString(font, title, x + 8, y + 7, 0xffdcfff0, false);
        ZhiziPanelTheme.underline(graphics, x + 8, y + 17, font.width(title));
        graphics.fill(formX - 3, y + 22, x + panelWidth - 4, y + panelHeight - 4, ZhiziPanelTheme.REGION);
        if (listView) {
            graphics.fill(x + 4, y + 22, formX - 7, y + panelHeight - 4, ZhiziPanelTheme.REGION);
            for (int i = scroll; i < Math.min(entries.size(), scroll + visibleRows()); i++)
                graphics.renderItem(stack(entries.get(i).icon()), x + 8, y + 26 + (i - scroll) * 19);
        }
        if (view == MemoBook.View.ATTACH) {
            graphics.drawString(font, label("choose"), formX, y + 29, 0xff293735, false);
        } else {
            for (var field : new EditBox[]{heading, amount, opacity, color}) {
                if (field == null) continue;
                graphics.fill(field.getX() - 4, field.getY() - 5, field.getX() + field.getWidth() + 4, field.getY() + 13, 0xFFE3E6EE);
                graphics.renderOutline(field.getX() - 4, field.getY() - 5, field.getWidth() + 8, 18, ZhiziPanelTheme.GREEN);
            }
            graphics.fill(formX, y + 25, formX + 18, y + 43, 0xFF53615F);
            graphics.renderOutline(formX, y + 25, 18, 18, 0xFFA7FFE0);
            graphics.renderOutline(formX + 1, y + 26, 16, 16, ZhiziPanelTheme.GREEN);
            graphics.renderItem(stack(icon), formX + 1, y + 26);
            String count = contents.getValue().length() + "/" + BODY_LIMIT;
            graphics.drawString(font, count, x + panelWidth - 8 - font.width(count),
                contents.getY() + contents.getHeight() + 2, 0xFF40515D, false);
            if (canSetIcon()) {
                for (int i = 0; i < inventoryColumns(); i++) {
                    int sx = formX + i * 18;
                    graphics.fill(sx, hotbarY(), sx + 17, hotbarY() + 17, 0xff89928e);
                    graphics.renderItem(minecraft.player.getInventory().getItem(inventoryRow * 9 + i), sx, hotbarY());
                }
            }
        }
    }

    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        if (dragging >= 0) graphics.renderItem(minecraft.player.getInventory().getItem(dragging), mouseX - 8, mouseY - 8);
        if (canSetIcon() && iconArea().contains(mouseX, mouseY)) graphics.renderTooltip(font, label("icon_slot"), mouseX, mouseY);
    }

    @Override public boolean isPauseScreen() { return false; }
}
