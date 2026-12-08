package cn.blockforge.zhizi.client.screen;

import cn.blockforge.zhizi.search.PinyinSearch;
import cn.blockforge.zhizi.menu.SfmLabelMenu;
import cn.blockforge.zhizi.network.SfmLabelPayloads;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

public final class SfmLabelScreen extends AbstractContainerScreen<SfmLabelMenu> {
    private static final int VISIBLE = 6;
    private EditBox search, input;
    private final Button[] rows = new Button[VISIBLE];
    private int offset;

    public SfmLabelScreen(SfmLabelMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = 214;
        imageHeight = 201;
    }

    @Override protected void init() {
        String query = search == null ? "" : search.getValue();
        String edit = input == null ? "" : input.getValue();
        super.init();
        search = addRenderableWidget(new EditBox(font, leftPos + 12, topPos + 24, 190, 17,
            Component.translatable("gui.zhizi.c7.workspace.search_devices")));
        search.setMaxLength(64);
        search.setHint(Component.translatable("gui.zhizi.c7.sfm.label_search"));
        search.setValue(query);
        search.setResponder(value -> { offset = 0; updateRows(); });
        input = addRenderableWidget(new EditBox(font, leftPos + 12, topPos + 174, 133, 18, title));
        input.setMaxLength(64);
        input.setHint(Component.translatable("gui.zhizi.c7.sfm.label"));
        input.setValue(edit);
        for (int i = 0; i < VISIBLE; i++) {
            int row = i;
            rows[i] = addRenderableWidget(Button.builder(Component.empty(), button -> {
                var values = filtered();
                if (offset + row < values.size()) input.setValue(values.get(offset + row));
            }).bounds(leftPos + 12, topPos + 46 + i * 19, 190, 17).build());
        }
        addRenderableWidget(Button.builder(Component.literal("+"), button -> edit(false))
            .bounds(leftPos + 154, topPos + 174, 22, 18).build());
        addRenderableWidget(Button.builder(Component.literal("−"), button -> edit(true))
            .bounds(leftPos + 180, topPos + 174, 22, 18).build());
        updateRows();
    }

    private void edit(boolean remove) {
        String label = input.getValue().strip();
        if (!label.isEmpty()) SfmLabelPayloads.edit(menu, label, remove);
    }

    private List<String> filtered() {
        var query = PinyinSearch.query(search.getValue());
        return menu.labels().stream().filter(query::matches).toList();
    }

    private void updateRows() {
        var found = filtered();
        offset = Math.clamp(offset, 0, Math.max(0, found.size() - VISIBLE));
        for (int i = 0; i < rows.length; i++) {
            final var button = rows[i];
            if (button == null) continue;
            button.active = button.visible = offset + i < found.size();
            if (button.active) button.setMessage(Component.literal(font.plainSubstrByWidth(found.get(offset + i), 176)));
        }
    }

    @Override protected void containerTick() { updateRows(); }

    @Override public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (vertical == 0 || !isHovering(12, 46, 190, 114, x, y)) return super.mouseScrolled(x, y, horizontal, vertical);
        offset += vertical > 0 ? -1 : 1;
        updateRows();
        return true;
    }

    @Override protected void renderBg(GuiGraphics graphics, float partial, int x, int y) {
        ZhiziPanelTheme.frame(graphics, leftPos, topPos, imageWidth, imageHeight);
        graphics.fill(leftPos + 8, topPos + 22, leftPos + imageWidth - 8, topPos + imageHeight - 6, ZhiziPanelTheme.REGION);
    }

    @Override protected void renderLabels(GuiGraphics graphics, int x, int y) {
        graphics.drawString(font, title, 12, 10, 0xff30343c, false);
        ZhiziPanelTheme.underline(graphics, 12, 20, font.width(title));
    }
}
