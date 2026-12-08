package cn.blockforge.zhizi.computer.runtime;

import cn.blockforge.zhizi.computer.api.ComputerTypes.ComputerBudget;
import java.lang.ref.WeakReference;
import java.util.*;
import java.util.function.Function;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/** Actual game-bus Post entry, independent of dispatcher runtime and membership authentication. */
@EventBusSubscriber(modid = "zhizi")
public final class ComputerWorldService {
    private ComputerWorldService() {}
    /** C1 installs a per-level authority; C2/C3 extend that authority, not a second tick loop. */
    public interface Authority {
        void register(ComputerEndpoint device);
        void unregister(ComputerEndpoint device);
        void invalidate(ComputerEndpoint device);
        void refreshProofs(long now, List<ComputerEndpoint> loaded);
        void runDue(long now, ComputerBudget worldBudget);
    }
    private static Function<ServerLevel, Authority> factory = ComputerAuthority::new;
    private static final Map<ServerLevel, State> LEVELS = new WeakHashMap<>();
    private static final class State {
        final Authority authority;
        final Map<UUID, WeakReference<ComputerEndpoint>> loaded = new LinkedHashMap<>();
        long lastTick = Long.MIN_VALUE;
        State(ServerLevel level) { authority = Objects.requireNonNull(factory.apply(level)); }
    }
    public static void installAuthority(Function<ServerLevel, Authority> next) {
        if (!LEVELS.isEmpty()) throw new IllegalStateException("install computer authority before worlds load");
        factory = Objects.requireNonNull(next);
    }
    public static void publishDefinitions(cn.blockforge.zhizi.computer.core.ComputerDefinitionSnapshot next) {
        for (var state : LEVELS.values()) if (state.authority instanceof ComputerAuthority concrete) concrete.publishDefinitions(next);
    }
    public static ComputerAuthority authority(ServerLevel level) {
        var state = LEVELS.computeIfAbsent(level, State::new);
        if (!(state.authority instanceof ComputerAuthority concrete)) throw new IllegalStateException("computer authority type");
        return concrete;
    }
    public static void register(ComputerEndpoint device) {
        if (!(device.getLevel() instanceof ServerLevel level) || !device.actual()) return;
        var state = LEVELS.computeIfAbsent(level, State::new);
        if (state.loaded.size() >= ComputerAuthority.MAX_LOADED && !state.loaded.containsKey(device.registration())) return;
        var previous = state.loaded.put(device.registration(), new WeakReference<>(device));
        if (previous == null || previous.get() != device) state.authority.register(device);
    }
    public static void unregister(ComputerEndpoint device) {
        if (!(device.getLevel() instanceof ServerLevel level)) return;
        var state = LEVELS.get(level);
        if (state != null && state.loaded.remove(device.registration()) != null) state.authority.unregister(device);
        // Keep the once-Post guard and bounded pending queue across same-tick endpoint replacement.
    }
    public static void invalidate(ComputerEndpoint device) {
        if (device.getLevel() instanceof ServerLevel level) {
            var state = LEVELS.get(level); if (state != null) state.authority.invalidate(device);
        }
    }
    @SubscribeEvent public static void serverLevelPost(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        var state = LEVELS.get(level);
        if (state == null || state.lastTick == level.getGameTime()) return;
        state.lastTick = level.getGameTime();
        var loaded = new ArrayList<ComputerEndpoint>();
        state.loaded.values().removeIf(reference -> {
            var device = reference.get();
            if (device == null) return true;
            if (device.getLevel() != level || !device.actual()) {
                state.authority.unregister(device); return true;
            }
            loaded.add(device); return false;
        });
        state.authority.refreshProofs(level.getGameTime(), List.copyOf(loaded));
        // Frozen ordering: refresh every domain first; only then pending commands and bounded due work.
        state.authority.runDue(level.getGameTime(), new ComputerBudget(256, 32));
    }
}
