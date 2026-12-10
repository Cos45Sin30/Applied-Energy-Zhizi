package cn.blockforge.zhizi.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

public final class ClientScreens {
    private ClientScreens() {}

    public static Screen current(Minecraft client) {
        return client.gui.screen();
    }

    public static boolean hudHidden(Minecraft client) {
        return client.gui.hud.isHidden();
    }

    public static void open(Screen screen) {
        var client = Minecraft.getInstance();
        client.gui.setScreen(screen);
    }
}
