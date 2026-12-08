package cn.blockforge.zhizi.memo;

import cn.blockforge.zhizi.registry.ZhiziRegistries;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.network.PacketDistributor;

public final class MemoBook extends SavedData {
    static final int LIMIT = 48;
    static final String BUBBLE_PREFIX = "zhizi:memo/";
    static final String BUBBLE_HEADER = BUBBLE_PREFIX + "2\n";
    private static final String GIFT = "zhizi_memo_given";
    private static final String OWNER = "zhizi_memo_owner";
    private static final String MARKER = "zhizi_memo_entry";
    private static final SavedData.Factory<MemoBook> FACTORY = new SavedData.Factory<>(MemoBook::new, MemoBook::load, null);

    private final Map<UUID, Entry> entries = new LinkedHashMap<>();
    private final Map<UUID, Appearance> appearances = new HashMap<>();
    private final Map<ServerPlayer, EditView> editViews = new WeakHashMap<>();

    record Appearance(int opacity, int color) {}
    enum Timer { NONE, MINUTES, HALF_HOURS, HOURS, DAYS, SUNRISE, SUNSET, RAIN, STORM, CLEAR, GAME_TIME }
    enum Audience { OFF, SELF, NEARBY, ALL }
    enum Ring { BELL, CHIME, NOTE }
    enum View { BOOK, QUICK, ATTACH, BUBBLE, HUD }
    enum Action { SAVE, DELETE, ATTACH, DETACH, APPEARANCE }

    record Anchor(String dimension, BlockPos position, UUID hit) {}
    private record EditView(View view, UUID entry, BlockPos pos) {}

    record Entry(UUID id, UUID owner, String icon, String title, String body, Timer timer, int amount,
                 Audience sound, Audience notice, Ring ring, long deadline, boolean armed, boolean fired, Anchor anchor) {
        Entry anchor(Anchor next) {
            return new Entry(id, owner, icon, title, body, timer, amount, sound, notice, ring, deadline, armed, fired, next);
        }

        Entry timerState(boolean nextArmed, boolean nextFired) {
            return new Entry(id, owner, icon, title, body, timer, amount, sound, notice, ring, deadline, nextArmed, nextFired, anchor);
        }
    }

    static MemoBook get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, "zhizi_memo_book");
    }

    public static void registerEvents() {
        var bus = net.neoforged.neoforge.common.NeoForge.EVENT_BUS;
        bus.addListener(MemoNotebookItem::interact);
        bus.addListener(MemoBook::onDrops);
        bus.addListener(MemoBook::refreshLoadedBubble);
        bus.addListener((net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent event) -> {
            if (event.getEntity() instanceof ServerPlayer player) login(player);
        });
        bus.addListener((net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerRespawnEvent event) -> {
            if (event.getEntity() instanceof ServerPlayer player) login(player);
        });
        bus.addListener((net.neoforged.neoforge.event.tick.ServerTickEvent.Post event) -> tick(event.getServer()));
    }

    public static boolean isNotebook(ItemStack stack) {
        return stack.is(ZhiziRegistries.MEMO_NOTEBOOK.get());
    }

    static boolean owns(ServerPlayer player, ItemStack stack) {
        var data = stack.get(DataComponents.CUSTOM_DATA);
        if (!isNotebook(stack) || data == null) return false;
        var tag = data.copyTag();
        return tag.hasUUID(OWNER) && player.getUUID().equals(tag.getUUID(OWNER));
    }

    public static void login(ServerPlayer player) {
        var given = player.getPersistentData();
        if (!given.getBoolean(GIFT)) give(player);
        get(player.getServer()).show(player, View.HUD, null, "");
    }

    private static void give(ServerPlayer player) {
        var stack = ZhiziRegistries.MEMO_NOTEBOOK.get().getDefaultInstance();
        net.minecraft.world.item.component.CustomData.update(DataComponents.CUSTOM_DATA, stack,
            tag -> tag.putUUID(OWNER, player.getUUID()));
        if (player.getInventory().add(stack)) player.getPersistentData().putBoolean(GIFT, true);
    }

    public static void onDrops(net.neoforged.neoforge.event.entity.living.LivingDropsEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (event.getDrops().removeIf(item -> owns(player, item.getItem()))) player.getPersistentData().remove(GIFT);
    }

    void show(ServerPlayer player, View view, BlockPos pos, String icon) {
        var data = new CompoundTag();
        data.putString("view", view.name());
        data.put("appearance", encodeAppearance(appearances.getOrDefault(player.getUUID(), new Appearance(85, 0xffffff))));
        var list = new ListTag();
        UUID bubble = null;
        if (view == View.BUBBLE) {
            var entry = entries.values().stream().filter(row -> attached(row, player, pos)).findFirst().orElseThrow();
            list.add(encode(entry));
            bubble = entry.id;
        } else {
            entries.values().stream().filter(entry -> entry.owner.equals(player.getUUID()))
                .filter(entry -> view != View.HUD || entry.anchor == null)
                .forEach(entry -> list.add(encode(entry)));
        }
        data.put("entries", list);
        if (pos != null) data.putLong("pos", pos.asLong());
        if (!icon.isEmpty()) data.putString("suggestedIcon", icon);
        if (view != View.HUD) editViews.put(player, new EditView(view, bubble, pos));
        if (player.connection.hasChannel(MemoPackets.State.TYPE))
            PacketDistributor.sendToPlayer(player, new MemoPackets.State(data));
    }

    void edit(ServerPlayer player, CompoundTag data) {
        if (!owns(player, player.getMainHandItem()) && !owns(player, player.getOffhandItem())) return;
        var action = choice(Action.class, data.getString("action"), null);
        var view = editViews.get(player);
        if (action == null || view == null) return;
        var owner = player.getUUID();
        var id = data.hasUUID("id") ? data.getUUID("id") : null;
        var entry = entries.get(id);
        boolean mine = entry != null && entry.owner.equals(owner);
        switch (action) {
            case APPEARANCE -> appearances.put(owner, appearance(data));
            case DELETE -> {
                if (!mine || entry.anchor != null) return;
                entries.remove(id);
            }
            case ATTACH -> {
                if (view.view != View.ATTACH || !mine || entry.anchor != null) return;
                var pos = view.pos;
                if (!near(player, pos) || player.serverLevel().getBlockState(pos).isAir()
                    || entries.values().stream().anyMatch(other -> attached(other, player, pos))) return;
                var attached = spawn(player.serverLevel(), pos, entry);
                if (attached == null) return;
                entries.put(id, entry.anchor(attached));
            }
            case DETACH -> {
                if (!mine || entry.anchor == null || !id.equals(view.entry) || !nearAnchor(player, entry)) return;
                remove(player.serverLevel(), entry.anchor);
                entries.put(id, entry.anchor(null));
            }
            case SAVE -> {
                if (view.view == View.ATTACH || id != null && entry == null) return;
                if (entry != null && (entry.anchor == null ? !mine : !id.equals(view.entry) || !nearAnchor(player, entry))) return;
                if (view.view == View.BUBBLE && (entry == null || !id.equals(view.entry))) return;
                if (entry == null && ownedCount(owner) >= LIMIT) return;
                var timer = choice(Timer.class, data.getString("timer"), Timer.NONE);
                int amount = Math.clamp(data.getInt("amount"), timer == Timer.GAME_TIME ? 0 : 1,
                    timer == Timer.GAME_TIME ? 23999 : 1000000);
                var next = new Entry(entry == null ? UUID.randomUUID() : id, entry == null ? owner : entry.owner,
                    icon(data.getString("icon")), cut(data.getString("title"), 72), cut(data.getString("body"), 240),
                    timer, amount, choice(Audience.class, data.getString("sound"), Audience.OFF),
                    choice(Audience.class, data.getString("notice"), Audience.SELF),
                    choice(Ring.class, data.getString("ring"), Ring.BELL),
                    entry != null && entry.timer == timer && entry.amount == amount && !data.getBoolean("restart")
                        ? entry.deadline : deadline(timer, amount),
                    entry != null && entry.timer == timer && entry.amount == amount && entry.armed && !data.getBoolean("restart"),
                    entry != null && entry.timer == timer && entry.amount == amount && entry.fired && !data.getBoolean("restart"),
                    entry == null ? null : entry.anchor);
                entries.put(next.id, next);
                if (next.anchor != null) {
                    var entity = player.serverLevel().getEntity(next.anchor.hit);
                    if (entity != null) updateBubble(entity, next);
                }
            }
        }
        editViews.remove(player);
        setDirty();
        var updated = entries.get(id);
        if (updated != null && updated.anchor != null) {
            var holder = player.getServer().getPlayerList().getPlayer(updated.owner);
            if (holder != null && holder != player) show(holder, View.HUD, null, "");
        }
        show(player, View.HUD, null, "");
    }

    private long ownedCount(UUID player) {
        return entries.values().stream().filter(entry -> entry.owner.equals(player)).count();
    }

    private static String icon(String value) {
        var key = ResourceLocation.tryParse(value);
        return key != null && BuiltInRegistries.ITEM.containsKey(key) ? key.toString() : "minecraft:paper";
    }

    static boolean near(ServerPlayer player, BlockPos pos) {
        return player.serverLevel().isLoaded(pos)
            && player.distanceToSqr(pos.getCenter()) <= Math.pow(player.blockInteractionRange() + 1, 2);
    }

    private static boolean nearAnchor(ServerPlayer player, Entry entry) {
        return attached(entry, player, entry.anchor.position) && near(player, entry.anchor.position);
    }

    private static boolean attached(Entry entry, ServerPlayer player, BlockPos pos) {
        return entry.anchor != null && entry.anchor.position.equals(pos)
            && entry.anchor.dimension.equals(player.level().dimension().location().toString());
    }

    boolean openAttached(ServerPlayer player, UUID id) {
        var entry = entries.get(id);
        if (entry == null || entry.anchor == null || !nearAnchor(player, entry)) return false;
        show(player, View.BUBBLE, entry.anchor.position, "");
        return true;
    }

    boolean openAttached(ServerPlayer player, BlockPos pos) {
        var entry = entries.values().stream().filter(row -> attached(row, player, pos)).findFirst().orElse(null);
        return entry != null && openAttached(player, entry.id);
    }

    static UUID marker(net.minecraft.world.entity.Entity entity) {
        var tag = entity.getPersistentData();
        return tag.hasUUID(MARKER) ? tag.getUUID(MARKER) : null;
    }

    private static Anchor spawn(ServerLevel level, BlockPos pos, Entry entry) {
        var hit = EntityType.INTERACTION.create(level);
        if (hit == null) return null;
        var tag = new CompoundTag();
        tag.putFloat("width", 1.2f);
        tag.putFloat("height", 1.25f);
        hit.load(tag);
        hit.setPos(pos.getX() + .5, pos.getY() + 1.1, pos.getZ() + .5);
        hit.getPersistentData().putUUID(MARKER, entry.id);
        updateBubble(hit, entry);
        if (!level.addFreshEntity(hit)) return null;
        return new Anchor(level.dimension().location().toString(), pos, hit.getUUID());
    }

    private static void updateBubble(net.minecraft.world.entity.Entity entity, Entry entry) {
        entity.setCustomName(Component.literal(BUBBLE_HEADER + entry.icon + "\n" + (entry.timer != Timer.NONE ? "1" : "0")
            + "\n" + entry.title.replace('\n', ' ').replace('\r', ' ') + "\n" + entry.body));
        entity.setCustomNameVisible(false);
    }

    private static void refreshLoadedBubble(net.neoforged.neoforge.event.entity.EntityJoinLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getEntity() instanceof net.minecraft.world.entity.Interaction hit)
            || hit.getCustomName() == null || !hit.getCustomName().getString().startsWith(BUBBLE_PREFIX)
            || hit.getCustomName().getString().startsWith(BUBBLE_HEADER)) return;
        var entry = get(level.getServer()).entries.get(marker(hit));
        if (entry != null && entry.anchor != null && entry.anchor.hit.equals(hit.getUUID())) updateBubble(hit, entry);
    }

    private static void remove(ServerLevel level, Anchor anchor) {
        var entity = level.getEntity(anchor.hit);
        if (entity != null) entity.discard();
    }

    static Component title(Entry entry) { return title(entry.title, entry.icon); }

    static Component title(String custom, String icon) {
        if (!custom.isBlank()) return Component.literal(custom);
        var key = ResourceLocation.tryParse(icon);
        var item = key == null ? net.minecraft.world.item.Items.PAPER : BuiltInRegistries.ITEM.get(key);
        return item.getDefaultInstance().getHoverName();
    }

    static long deadline(Timer timer, int value) {
        long minutes = switch (timer) {
            case MINUTES -> value;
            case HALF_HOURS -> 30L * value;
            case HOURS -> 60L * value;
            case DAYS -> 1440L * value;
            default -> 0;
        };
        return minutes == 0 ? 0 : System.currentTimeMillis() + minutes * 60_000L;
    }

    public static void tick(MinecraftServer server) {
        if (server.getTickCount() % 20 != 0) return;
        var book = get(server);
        var updated = new LinkedHashSet<UUID>();
        for (var row : book.entries.entrySet()) {
            var entry = row.getValue();
            if (entry.fired || entry.timer == Timer.NONE) continue;
            var owner = server.getPlayerList().getPlayer(entry.owner);
            ServerLevel level = entry.anchor == null ? (owner == null ? null : owner.serverLevel())
                : level(server, entry.anchor.dimension);
            if (level == null) continue;
            var pos = entry.anchor == null ? owner.blockPosition() : entry.anchor.position;
            if (!entry.armed && entry.deadline != 0 && System.currentTimeMillis() >= entry.deadline) {
                book.fire(server, entry, level, pos);
                row.setValue(entry.timerState(true, true));
            } else if (entry.deadline == 0 && level.isLoaded(pos)) {
                boolean active = condition(entry, level, pos);
                if (active == entry.armed) continue;
                if (active) {
                    book.fire(server, entry, level, pos);
                    row.setValue(entry.timerState(true, true));
                } else {
                    row.setValue(entry.timerState(false, false));
                }
            } else continue;
            updated.add(entry.owner);
        }
        if (!updated.isEmpty()) book.setDirty();
        for (var player : server.getPlayerList().getPlayers())
            if (updated.contains(player.getUUID())) book.show(player, View.HUD, null, "");
    }

    private static ServerLevel level(MinecraftServer server, String dimension) {
        var key = ResourceLocation.tryParse(dimension);
        return key == null ? null : server.getLevel(net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION, key));
    }

    private static boolean condition(Entry entry, ServerLevel level, BlockPos pos) {
        long time = Math.floorMod(level.getDayTime(), 24000);
        return switch (entry.timer) {
            case SUNRISE -> time < 24;
            case SUNSET -> time >= 12000 && time < 12024;
            case GAME_TIME -> Math.floorMod(time - entry.amount, 24000) < 24;
            case RAIN -> level.isRaining() && level.getBiome(pos).value().getPrecipitationAt(pos)
                == net.minecraft.world.level.biome.Biome.Precipitation.RAIN;
            case STORM -> level.isThundering();
            case CLEAR -> !level.isRaining();
            default -> false;
        };
    }

    private void fire(MinecraftServer server, Entry entry, ServerLevel level, BlockPos pos) {
        var sound = switch (entry.ring) {
            case BELL -> SoundEvents.NOTE_BLOCK_BELL.value();
            case CHIME -> SoundEvents.NOTE_BLOCK_CHIME.value();
            case NOTE -> SoundEvents.NOTE_BLOCK_PLING.value();
        };
        for (var player : server.getPlayerList().getPlayers()) {
            if (receives(entry.sound, player, entry.owner, level, pos)) {
                player.playNotifySound(sound, SoundSource.PLAYERS, 1f, 1f);
            }
            if (receives(entry.notice, player, entry.owner, level, pos))
                player.sendSystemMessage(Component.translatable("memo.zhizi.alert", title(entry), entry.body));
        }
    }

    private static boolean receives(Audience scope, ServerPlayer player, UUID owner, ServerLevel level, BlockPos pos) {
        return switch (scope) {
            case OFF -> false;
            case SELF -> player.getUUID().equals(owner);
            case NEARBY -> player.serverLevel() == level && player.distanceToSqr(pos.getCenter()) <= 900;
            case ALL -> true;
        };
    }

    static <E extends Enum<E>> E choice(Class<E> type, String value, E fallback) {
        try { return Enum.valueOf(type, value); }
        catch (IllegalArgumentException invalid) { return fallback; }
    }

    private static String cut(String value, int max) {
        int count = value.codePointCount(0, value.length());
        return value.substring(0, value.offsetByCodePoints(0, Math.min(max, count)));
    }

    static Appearance appearance(CompoundTag tag) {
        return new Appearance(Math.clamp(tag.getInt("opacity"), 10, 100), tag.getInt("color") & 0xffffff);
    }

    static CompoundTag encodeAppearance(Appearance appearance) {
        var tag = new CompoundTag();
        tag.putInt("opacity", appearance.opacity);
        tag.putInt("color", appearance.color);
        return tag;
    }

    static CompoundTag encode(Entry entry) {
        var tag = new CompoundTag();
        tag.putUUID("id", entry.id);
        tag.putUUID("owner", entry.owner);
        tag.putString("icon", entry.icon);
        tag.putString("title", entry.title);
        tag.putString("body", entry.body);
        tag.putString("timer", entry.timer.name());
        tag.putInt("amount", entry.amount);
        tag.putString("sound", entry.sound.name());
        tag.putString("notice", entry.notice.name());
        tag.putString("ring", entry.ring.name());
        tag.putLong("deadline", entry.deadline);
        tag.putBoolean("armed", entry.armed);
        tag.putBoolean("fired", entry.fired);
        if (entry.anchor != null) {
            var anchor = new CompoundTag();
            anchor.putString("dimension", entry.anchor.dimension);
            anchor.putLong("pos", entry.anchor.position.asLong());
            anchor.putUUID("hit", entry.anchor.hit);
            tag.put("anchor", anchor);
        }
        return tag;
    }

    static Entry decode(CompoundTag tag) {
        var attached = tag.getCompound("anchor");
        var anchor = attached.hasUUID("hit") ? new Anchor(attached.getString("dimension"),
            BlockPos.of(attached.getLong("pos")), attached.getUUID("hit")) : null;
        return new Entry(tag.getUUID("id"), tag.getUUID("owner"), icon(tag.getString("icon")), tag.getString("title"), tag.getString("body"),
            choice(Timer.class, tag.getString("timer"), Timer.NONE), tag.getInt("amount"),
            choice(Audience.class, tag.getString("sound"), Audience.OFF), choice(Audience.class, tag.getString("notice"), Audience.OFF),
            choice(Ring.class, tag.getString("ring"), Ring.BELL), tag.getLong("deadline"), tag.getBoolean("armed"), tag.getBoolean("fired"), anchor);
    }

    private static MemoBook load(CompoundTag tag, HolderLookup.Provider registries) {
        var book = new MemoBook();
        for (var value : tag.getList("entries", Tag.TAG_COMPOUND)) {
            var entry = decode((CompoundTag) value);
            book.entries.put(entry.id, entry);
        }
        for (var value : tag.getList("appearances", Tag.TAG_COMPOUND)) {
            var appearance = (CompoundTag) value;
            book.appearances.put(appearance.getUUID("owner"), appearance(appearance));
        }
        return book;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        var saved = new ListTag();
        entries.values().forEach(entry -> saved.add(encode(entry)));
        tag.put("entries", saved);
        var preferences = new ListTag();
        appearances.forEach((id, appearance) -> {
            var value = encodeAppearance(appearance);
            value.putUUID("owner", id);
            preferences.add(value);
        });
        tag.put("appearances", preferences);
        return tag;
    }
}
