package cn.blockforge.zhizi.computer.item;

import cn.blockforge.zhizi.computer.api.ComputerTypes.ProfileId;
import cn.blockforge.zhizi.computer.hardware.HardwareProfile;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** Base translation plus exactly one stage suffix. ItemStack custom-name handling remains vanilla. */
public final class ComputerHardwareItem extends Item {
    private final ProfileId profile;
    private final HardwareProfile.Kind kind;
    private final HardwareProfile.Stage stage;
    public ComputerHardwareItem(Properties properties, ProfileId profile, HardwareProfile.Kind kind, HardwareProfile.Stage stage) {
        super(properties); this.profile = profile; this.kind = kind; this.stage = stage;
    }
    public ProfileId profileId() { return profile; }
    public HardwareProfile.Kind hardwareKind() { return kind; }
    public HardwareProfile.Stage stage() { return stage; }
    @Override public Component getName(ItemStack stack) {
        String base = kind == HardwareProfile.Kind.DISK ? profile.value().getPath().replaceAll("_(np|bp|dp|zmp)$", "")
            : kind.name().toLowerCase(java.util.Locale.ROOT);
        return Component.translatable("item.zhizi." + base).append(" " + stage.name());
    }
}
