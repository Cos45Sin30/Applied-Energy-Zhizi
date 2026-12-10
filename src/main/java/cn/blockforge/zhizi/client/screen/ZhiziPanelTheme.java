package cn.blockforge.zhizi.client.screen;

import net.minecraft.client.gui.GuiGraphicsExtractor;

public final class ZhiziPanelTheme {
    public static final int GREEN = 0xFF244F43;
    public static final int WORKSPACE = 0xFFA2A5B7;
    public static final int REGION = 0xFFCCD0DC;

    private ZhiziPanelTheme() {}

    public static void frame(GuiGraphicsExtractor gui, int x, int y, int width, int height) {
        gui.fill(x - 6, y - 6, x + width + 6, y + height + 6, 0xFF303030);
        gui.fill(x - 5, y - 5, x + width + 5, y + height + 5, 0xFFC6C6C6);
        gui.outline(x - 4, y - 4, width + 8, height + 8, 0xFFF2F2F2);
        gui.fill(x, y, x + width, y + height, WORKSPACE);
        gui.outline(x, y, width, height, 0xFF626876);
        nut(gui, x - 5, y - 5);
        nut(gui, x + width + 1, y - 5);
        nut(gui, x + width + 1, y + height + 1);
    }

    private static void nut(GuiGraphicsExtractor gui, int x, int y) {
        gui.fill(x + 1, y, x + 3, y + 4, 0xFFEEF5F9);
        gui.fill(x, y + 1, x + 4, y + 3, 0xFF82939D);
        gui.fill(x + 1, y + 1, x + 3, y + 3, 0xFF34434B);
        gui.fill(x + 1, y + 3, x + 3, y + 4, 0xFF576F7B);
    }

    public static void underline(GuiGraphicsExtractor gui, int x, int y, int width) {
        if (width > 0) gui.fill(x, y, x + width, y + 1, 0xFF49CDCC);
    }

    public static void scrollbar(GuiGraphicsExtractor gui, int x, int y, int width, int height) {
        gui.fill(x, y, x + width, y + height, 0xFF757987);
        gui.outline(x, y, width, height, GREEN);
    }
}
