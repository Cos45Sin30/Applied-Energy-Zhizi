package cn.blockforge.zhizi.compat.magic;

import appeng.api.config.Actionable;
import cn.blockforge.zhizi.access.ResourceKeys;
import cn.blockforge.zhizi.access.ResourcePort;
import cn.blockforge.zhizi.access.UnavailableResourcePort;
import java.lang.reflect.Method;
import java.lang.reflect.InvocationTargetException;
import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.capabilities.BlockCapability;

/** Optional scalar resources. Each API is resolved once, and the live block is resolved per operation. */
public final class MagicSupport {
    private MagicSupport() {}

    private interface Adapter {
        Object find(ServerLevel level, BlockPos position, Direction side);
        int stored(Object storage);
        int move(Object storage, int amount, boolean extracting, boolean simulate);
    }

    private static final class Ars {
        private static final Adapter ADAPTER = bindSource();
    }

    private static final class Botania {
        private static final Adapter ADAPTER = bindMana();
    }

    private record FluixPool(Class<?> type, Method insert, Method extract) {
        private static final FluixPool API = bind();

        private static FluixPool bind() {
            if (!ModList.get().isLoaded("appbot")) return null;
            try {
                var type = Class.forName("appbot.block.FluixPoolBlockEntity");
                return new FluixPool(type, type.getMethod("insert", int.class, Actionable.class),
                    type.getMethod("extract", int.class, Actionable.class));
            } catch (ReflectiveOperationException | LinkageError unavailable) {
                return null;
            }
        }

        int move(Object pool, int amount, boolean extracting, boolean simulate) {
            return (int) invoke(extracting ? extract : insert, pool, amount,
                simulate ? Actionable.SIMULATE : Actionable.MODULATE);
        }
    }

    private static Adapter adapter(ResourceKeys.Magic key) {
        var mods = ModList.get();
        if (mods == null || !mods.isLoaded(key == ResourceKeys.Magic.SOURCE ? "ars_nouveau" : "botania")) return null;
        return key == ResourceKeys.Magic.SOURCE ? Ars.ADAPTER : Botania.ADAPTER;
    }

    public static boolean available(ResourceKeys.Magic key) {
        return adapter(key) != null;
    }

    public static boolean hasPort(ResourceKeys.Magic key, ServerLevel level, BlockPos pos, Direction side) {
        var api = adapter(key);
        return api != null && level.isLoaded(pos) && api.find(level, pos, side) != null;
    }

    public static ResourcePort<ResourcePort.Key> port(ResourceKeys.Magic key, ServerLevel level, BlockPos pos,
            Direction side, BooleanSupplier gate) {
        var api = adapter(key);
        return api == null ? new UnavailableResourcePort(ResourcePort.Status.UNSUPPORTED)
            : new MagicPort(key, api, level, pos.immutable(), side, gate);
    }

    private static Adapter bindSource() {
        try {
            var type = Class.forName("com.hollingsworth.arsnouveau.api.source.ISourceCap");
            var capability = BlockCapability.createSided(ResourceLocation.fromNamespaceAndPath("ars_nouveau", "source"), type);
            var stored = type.getMethod("getSource");
            var extract = type.getMethod("extractSource", int.class, boolean.class);
            var insert = type.getMethod("receiveSource", int.class, boolean.class);
            return new Adapter() {
                public Object find(ServerLevel level, BlockPos pos, Direction side) {
                    return level.getCapability(capability, pos, side);
                }

                public int stored(Object tank) {
                    return (int) invoke(stored, tank);
                }

                public int move(Object tank, int amount, boolean extracting, boolean simulate) {
                    return (int) invoke(extracting ? extract : insert, tank, amount, simulate);
                }
            };
        } catch (ReflectiveOperationException | LinkageError missing) {
            return null;
        }
    }

    private static Adapter bindMana() {
        for (String prefix : List.of("org.violetmoon.botania", "vazkii.botania")) {
            try {
                var type = Class.forName(prefix + ".api.mana.ManaPool");
                var stored = type.getMethod("getCurrentMana");
                var capacity = type.getMethod("getMaxMana");
                var receive = type.getMethod("receiveMana", int.class);
                return new Adapter() {
                    public Object find(ServerLevel level, BlockPos pos, Direction side) {
                        var block = level.getBlockEntity(pos);
                        if (!type.isInstance(block) || block.isRemoved()) return null;
                        var id = BuiltInRegistries.BLOCK.getKey(block.getBlockState().getBlock());
                        if (id.getNamespace().equals("botania") && (id.getPath().equals("creative_pool")
                                || id.getPath().endsWith("creative_mana_pool"))) return null;
                        return block;
                    }

                    public int stored(Object pool) {
                        return (int) invoke(stored, pool);
                    }

                    public int move(Object pool, int amount, boolean extracting, boolean simulate) {
                        var fluix = FluixPool.API;
                        if (fluix != null && fluix.type().isInstance(pool))
                            return fluix.move(pool, amount, extracting, simulate);
                        int before = stored(pool);
                        if (before < 0) return -1;
                        int maximum = (int) invoke(capacity, pool);
                        if (maximum < before || maximum < 0) return -1;
                        int actual = Math.min(amount, extracting ? before : maximum - before);
                        if (simulate || actual == 0) return actual;
                        invoke(receive, pool, extracting ? -actual : actual);
                        int after = stored(pool);
                        return extracting ? before - after : after - before;
                    }
                };
            } catch (ReflectiveOperationException | LinkageError missing) {
                // Try the previous namespace used by compatible ports.
            }
        }
        return null;
    }

    private static Object invoke(Method method, Object instance, Object... args) {
        try {
            return method.invoke(instance, args);
        } catch (InvocationTargetException ex) {
            if (ex.getCause() instanceof RuntimeException runtime) throw runtime;
            throw new IllegalStateException("MAGIC_PROVIDER_FAILED", ex.getCause());
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException("MAGIC_API_INACCESSIBLE", ex);
        }
    }

    private record MagicPort(ResourceKeys.Magic key, Adapter api, ServerLevel level, BlockPos pos,
            Direction side, BooleanSupplier gate) implements ResourcePort<ResourcePort.Key> {
        private Status status() {
            if (!level.isLoaded(pos)) return Status.UNAVAILABLE;
            return gate.getAsBoolean() ? Status.KNOWN : Status.BLOCKED;
        }

        @Override public Read<Key> read(int scans) {
            var status = status();
            if (status != Status.KNOWN) return new Read<>(status, List.of());
            if (scans < 1) return new Read<>(Status.INCOMPLETE, List.of());
            var storage = api.find(level, pos, side);
            if (storage == null) return new Read<>(Status.UNSUPPORTED, List.of());
            int amount = api.stored(storage);
            return amount < 0 ? new Read<>(Status.PROVIDER_VIOLATION, List.of())
                : new Read<>(Status.KNOWN, List.of(new Amount<>(key, amount)));
        }

        @Override public Result<Key> simulateExtract(Key resource, long amount) { return move(resource, amount, true, true); }
        @Override public Result<Key> extract(Key resource, long amount) { return move(resource, amount, true, false); }
        @Override public Result<Key> simulateInsert(Key resource, long amount) { return move(resource, amount, false, true); }
        @Override public Result<Key> insert(Key resource, long amount) { return move(resource, amount, false, false); }

        private Result<Key> move(Key resource, long amount, boolean extracting, boolean simulate) {
            var status = status();
            if (status != Status.KNOWN) return new Result<>(status, Optional.empty(), 0);
            if (resource != key) return new Result<>(Status.UNSUPPORTED, Optional.empty(), 0);
            if (amount <= 0) return new Result<>(Status.KNOWN, Optional.of(key), 0);
            var storage = api.find(level, pos, side);
            if (storage == null) return new Result<>(Status.UNSUPPORTED, Optional.empty(), 0);
            if (!gate.getAsBoolean()) return new Result<>(Status.BLOCKED, Optional.empty(), 0);
            return new Result<>(Status.KNOWN, Optional.of(key),
                api.move(storage, (int) Math.min(Integer.MAX_VALUE, amount), extracting, simulate));
        }
    }
}
