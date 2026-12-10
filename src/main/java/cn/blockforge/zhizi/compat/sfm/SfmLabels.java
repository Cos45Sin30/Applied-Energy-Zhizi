package cn.blockforge.zhizi.compat.sfm;

import appeng.api.parts.IPartHost;
import cn.blockforge.zhizi.blockentity.LogicEndpoint;
import cn.blockforge.zhizi.management.AccessPolicy;
import cn.blockforge.zhizi.membership.ZhiziMembershipSavedData;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

@EventBusSubscriber(modid="zhizi")
public final class SfmLabels {
    private static final Identifier GUN = Identifier.parse("sfm:labelgun");
    private static final Identifier ACTIVE_LABEL = Identifier.parse("sfm:active_label");
    private SfmLabels() {}

    public static boolean available() { return true; }

    public static boolean labelGunAvailable() {
        return BuiltInRegistries.ITEM.containsKey(GUN);
    }

    public static boolean canEdit(ServerPlayer player, LogicEndpoint endpoint) {
        var actor = player.getUUID();
        var data = ZhiziMembershipSavedData.get(player.level());
        return endpoint.ownerId().filter(actor::equals).isPresent()
            || data.writable() && data.access().allowed(actor, endpoint.instanceId(), AccessPolicy.Permission.EDIT);
    }

    public static java.util.Set<String> effectiveLabels(LogicEndpoint endpoint,
            cn.blockforge.zhizi.blockentity.DispatcherBlockEntity dispatcher) {
        var labels = new java.util.TreeSet<>(endpoint.logic().sfmLabels());
        if (endpoint.targetResolved() && endpoint.ownerClaim().filter(dispatcher.dispatcherId()::equals).isPresent())
            labels.addAll(dispatcher.sfmLabelsAt(endpoint.targetPosition()));
        return labels;
    }

    public static boolean isGun(net.minecraft.world.item.ItemStack stack) {
        return GUN.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()));
    }

    public static void exportNames(net.minecraft.world.item.ItemStack gun, java.util.List<String> labels) {
        if (!isGun(gun) || labels.isEmpty()) return;
        try {
            var type = holderType();
            var holder = type.getMethod("from", net.minecraft.world.item.ItemStack.class).invoke(null, gun);
            var existing = (java.util.Map<?, ?>) type.getMethod("labels").invoke(holder);
            var missing = labels.stream().filter(label -> !existing.containsKey(label)).toList();
            if (!missing.isEmpty()) {
                var copy = type.getMethod("toOwned").invoke(holder);
                var add = type.getMethod("getPositionsMut", String.class);
                for (var label : missing) add.invoke(copy, label);
                type.getMethod("save", net.minecraft.world.item.ItemStack.class).invoke(copy, gun);
            }
            var component = BuiltInRegistries.DATA_COMPONENT_TYPE.getValue(ACTIVE_LABEL);
            if (component != null && gun.get(component) == null)
                gun.getItem().getClass().getMethod("setActiveLabel", net.minecraft.world.item.ItemStack.class, String.class)
                    .invoke(null, gun, labels.getFirst());
        } catch (ReflectiveOperationException | LinkageError incompatible) {
            // SFM is optional and older versions may use another label API.
        }
    }

    private static Class<?> holderType() throws ClassNotFoundException {
        return Class.forName("ca.teamdman.sfm.common.label.LabelPositionHolder");
    }

    public static void importTargetLabels(ServerPlayer player, LogicEndpoint endpoint,
                                          net.minecraft.world.item.ItemStack gun) {
        if (!isGun(gun) || !endpoint.targetResolved() || !canEdit(player, endpoint)) return;
        try {
            var type = holderType();
            var holder = type.getMethod("from", net.minecraft.world.item.ItemStack.class).invoke(null, gun);
            var labels = (java.util.Set<?>) type.getMethod("getLabels", net.minecraft.core.BlockPos.class)
                .invoke(holder, endpoint.targetPosition());
            for (var candidate : labels) {
                if (!(candidate instanceof String label)) continue;
                try { endpoint.logic().editSfmLabel(label, false); }
                catch (IllegalArgumentException ignored) { }
            }
        } catch (ReflectiveOperationException | LinkageError incompatible) {
            // Keep compatibility optional.
        }
    }

    public static net.minecraft.world.item.ItemStack captureGun(Object packet, Object context) {
        try {
            var sender = context.getClass().getMethod("sender").invoke(context);
            if (!(sender instanceof ServerPlayer player) || player.isSpectator()) return null;
            var hand = (net.minecraft.world.InteractionHand) packet.getClass().getMethod("hand").invoke(packet);
            var gun = player.getItemInHand(hand);
            return isGun(gun) ? gun.copy() : null;
        } catch (ReflectiveOperationException | LinkageError incompatible) {
            return null;
        }
    }

    /** Apply the native gun's changes without removing unrelated labels from another gun. */
    public static void syncNativeGun(Object packet, Object context, net.minecraft.world.item.ItemStack before) {
        if (before == null) return;
        try {
            var sender = context.getClass().getMethod("sender").invoke(context);
            if (!(sender instanceof ServerPlayer player) || player.isSpectator()) return;
            var level = player.level();
            if (!level.getServer().isSameThread()) return;
            var pos = (net.minecraft.core.BlockPos) packet.getClass().getMethod("pos").invoke(packet);
            if (!level.isLoaded(pos) || player.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(pos)) > 64) return;
            var hand = (net.minecraft.world.InteractionHand) packet.getClass().getMethod("hand").invoke(packet);
            var after = player.getItemInHand(hand);
            if (!isGun(after) || net.minecraft.world.item.ItemStack.isSameItemSameComponents(before, after)) return;
            var type = holderType();
            var from = type.getMethod("from", net.minecraft.world.item.ItemStack.class);
            var oldHolder = from.invoke(null, before);
            var newHolder = from.invoke(null, after);
            var at = type.getMethod("getLabels", net.minecraft.core.BlockPos.class);
            var changed = new java.util.LinkedHashSet<net.minecraft.core.BlockPos>();
            changed.add(pos);
            if (Boolean.TRUE.equals(packet.getClass().getMethod("isContiguousModifierActive").invoke(packet))) {
                var labels = type.getMethod("labels");
                var oldLabels = (java.util.Map<?, ?>) labels.invoke(oldHolder);
                var newLabels = (java.util.Map<?, ?>) labels.invoke(newHolder);
                collectChangedPositions(oldLabels, newLabels, changed);
                collectChangedPositions(newLabels, oldLabels, changed);
            }
            for (var point : changed) {
                if (!level.isLoaded(point)) continue;
                var removed = new java.util.HashSet<>((java.util.Set<?>) at.invoke(oldHolder, point));
                var added = new java.util.HashSet<>((java.util.Set<?>) at.invoke(newHolder, point));
                var retained = new java.util.HashSet<>(removed);
                retained.retainAll(added);
                removed.removeAll(retained);
                added.removeAll(retained);
                if (!removed.isEmpty() || !added.isEmpty()) syncTarget(player, point, added, removed);
            }
        } catch (ReflectiveOperationException | LinkageError incompatible) {
            // The optional compatibility hook supports versions with the native gun API.
        }
    }

    private static void collectChangedPositions(java.util.Map<?, ?> from, java.util.Map<?, ?> to,
            java.util.Set<net.minecraft.core.BlockPos> changed) {
        from.forEach((label, value) -> {
            if (value instanceof java.util.Set<?> positions) {
                var other = to.get(label) instanceof java.util.Set<?> set ? set : java.util.Set.of();
                for (var point : positions) {
                    if (point instanceof Long packed && !other.contains(point))
                        changed.add(net.minecraft.core.BlockPos.of(packed));
                }
            }
        });
    }

    private static void syncTarget(ServerPlayer player, net.minecraft.core.BlockPos pos,
            java.util.Set<?> added, java.util.Set<?> removed) {
        var level = player.level();
        var data = ZhiziMembershipSavedData.get(level);
        if (!data.writable()) return;
        var claims = new cn.blockforge.zhizi.membership.WorldClaimService(level);
        var dispatchers = new java.util.HashSet<cn.blockforge.zhizi.blockentity.DispatcherBlockEntity>();
        for (var side : net.minecraft.core.Direction.values()) {
            var adjacent = pos.relative(side);
            if (!level.isLoaded(adjacent)) continue;
            var block = level.getBlockEntity(adjacent);
            if (block instanceof cn.blockforge.zhizi.blockentity.DispatcherBlockEntity dispatcher
                && dispatcher.primaryContactPositions().contains(pos)) dispatchers.add(dispatcher);
            LogicEndpoint endpoint = block instanceof LogicEndpoint direct ? direct : null;
            if (block instanceof IPartHost host && host.getPart(side.getOpposite()) instanceof LogicEndpoint part) endpoint = part;
            if (endpoint == null || !endpoint.targetResolved() || !endpoint.targetPosition().equals(pos) || !canEdit(player, endpoint)) continue;
            for (var label : removed) if (label instanceof String name) editLabel(endpoint, name, true);
            for (var label : added) if (label instanceof String name) editLabel(endpoint, name, false);
            endpoint.ownerClaim().ifPresent(id -> {
                if (claims.loaded(id) instanceof cn.blockforge.zhizi.blockentity.DispatcherBlockEntity owner)
                    dispatchers.add(owner);
            });
        }
        for (var dispatcher : dispatchers) {
            if (!data.access().allowed(player.getUUID(), dispatcher.instanceId(), AccessPolicy.Permission.EDIT)) continue;
            var labels = new java.util.HashSet<>(dispatcher.sfmLabelsAt(pos));
            labels.removeAll(removed);
            if (dispatcher.primaryContactPositions().contains(pos))
                for (var label : added) if (label instanceof String name) labels.add(name);
            dispatcher.syncSfmLabelsAt(pos, labels);
            dispatcher.scheduleSfmRefresh(player.getUUID());
        }
    }

    private static void editLabel(LogicEndpoint endpoint, String label, boolean remove) {
        try { endpoint.logic().editSfmLabel(label, remove); }
        catch (IllegalArgumentException invalid) { }
    }

    @SubscribeEvent(priority = net.neoforged.bus.api.EventPriority.HIGHEST)
    public static void onLabelGun(PlayerInteractEvent.RightClickBlock event) {
        boolean gun = GUN.equals(BuiltInRegistries.ITEM.getKey(event.getItemStack().getItem()));
        boolean emptyHand = event.getHand() == net.minecraft.world.InteractionHand.MAIN_HAND && event.getItemStack().isEmpty();
        if (!gun && !emptyHand || event.getEntity().isSpectator()) return;
        var block = event.getLevel().getBlockEntity(event.getPos());
        if (gun && block instanceof cn.blockforge.zhizi.blockentity.DispatcherBlockEntity dispatcher) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.SUCCESS);
            if (event.getEntity() instanceof ServerPlayer player) copyToDispatcher(player, dispatcher, event.getItemStack());
            return;
        }
        LogicEndpoint endpoint = block instanceof LogicEndpoint direct ? direct : null;
        if (block instanceof IPartHost host) {
            var selected = host.selectPartWorld(event.getHitVec().getLocation()).part;
            if (selected instanceof LogicEndpoint logic) endpoint = logic;
            else if (gun && (selected == null || selected == host.getPart(null))
                && host.getPart(event.getFace()) instanceof LogicEndpoint faceEndpoint) endpoint = faceEndpoint;
        }
        if (endpoint == null || endpoint.isRemoved()) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        if (!(event.getEntity() instanceof ServerPlayer player) || !canEdit(player, endpoint)) return;
        if (!gun) {
            cn.blockforge.zhizi.menu.SfmLabelMenu.open(player, endpoint);
            return;
        }
        var component = BuiltInRegistries.DATA_COMPONENT_TYPE.getValue(ACTIVE_LABEL);
        Object value = component == null ? null : event.getItemStack().get(component);
        if (!(value instanceof String label) || label.isBlank()) {
            cn.blockforge.zhizi.menu.SfmLabelMenu.open(player, endpoint);
            return;
        }
        try {
            endpoint.logic().editSfmLabel(label, false);
            refreshEndpoint(player, endpoint);
            clearExternalCopy(event.getItemStack(), event.getPos(), label);
            cn.blockforge.zhizi.persistence.CompoundTags.playerMessage(player, net.minecraft.network.chat.Component.translatable("message.zhizi.sfm_label", label), true);
        } catch (IllegalArgumentException ignored) {
            cn.blockforge.zhizi.persistence.CompoundTags.playerMessage(player, net.minecraft.network.chat.Component.translatable("message.zhizi.sfm_label_invalid"), true);
        }
    }

    private static void copyToDispatcher(ServerPlayer player, cn.blockforge.zhizi.blockentity.DispatcherBlockEntity dispatcher,
                                         net.minecraft.world.item.ItemStack gun) {
        var level = player.level();
        var data = ZhiziMembershipSavedData.get(level);
        if (!data.writable() || !data.access().allowed(player.getUUID(), dispatcher.instanceId(), AccessPolicy.Permission.EDIT)) return;
        try {
            var type = holderType();
            var holder = type.getMethod("from", net.minecraft.world.item.ItemStack.class).invoke(null, gun);
            var labels = (java.util.Map<?, ?>) type.getMethod("labels").invoke(holder);
            var positions = new java.util.TreeMap<String, java.util.Set<Long>>();
            int coordinateCount = 0;
            for (var entry : labels.entrySet()) {
                if (!(entry.getKey() instanceof String label) || label.isBlank() || label.length() > 64
                    || label.codePoints().anyMatch(Character::isISOControl) || !(entry.getValue() instanceof Iterable<?> values)) continue;
                var points = new java.util.HashSet<Long>();
                for (Object value : values) {
                    if (value instanceof Long point) points.add(point);
                    if (coordinateCount + points.size() > cn.blockforge.zhizi.blockentity.DispatcherBlockEntity.MAX_SFM_POSITIONS)
                        throw new IllegalArgumentException("SFM_POSITION_LIMIT");
                }
                if (positions.size() >= 128) throw new IllegalArgumentException("SFM_LABEL_LIMIT");
                positions.put(label, java.util.Set.copyOf(points));
                coordinateCount += points.size();
            }
            dispatcher.importSfmPositions(player.getUUID(), positions);
            cn.blockforge.zhizi.persistence.CompoundTags.playerMessage(player, net.minecraft.network.chat.Component.translatable("message.zhizi.sfm_gun_import", coordinateCount), true);
        } catch (ReflectiveOperationException | LinkageError | IllegalArgumentException invalid) {
            cn.blockforge.zhizi.persistence.CompoundTags.playerMessage(player, net.minecraft.network.chat.Component.translatable("message.zhizi.sfm_gun_import_failed"), true);
        }
    }

    public static void refreshEndpoint(ServerPlayer player, LogicEndpoint endpoint) {
        var claims = new cn.blockforge.zhizi.membership.WorldClaimService(player.level());
        if (endpoint.ownerClaim().isPresent()
            && claims.loaded(endpoint.ownerClaim().orElseThrow()) instanceof cn.blockforge.zhizi.blockentity.DispatcherBlockEntity dispatcher)
            dispatcher.scheduleSfmRefresh(player.getUUID());
    }

    private static void clearExternalCopy(net.minecraft.world.item.ItemStack stack, net.minecraft.core.BlockPos pos, String label) {
        try {
            var type = holderType();
            var holder = type.getMethod("from", net.minecraft.world.item.ItemStack.class).invoke(null, stack);
            if (!Boolean.TRUE.equals(type.getMethod("contains", String.class, net.minecraft.core.BlockPos.class).invoke(holder, label, pos))) return;
            var copy = type.getMethod("toOwned").invoke(holder);
            type.getMethod("remove", String.class, net.minecraft.core.BlockPos.class).invoke(copy, label, pos);
            type.getMethod("save", net.minecraft.world.item.ItemStack.class).invoke(copy, stack);
        } catch (ReflectiveOperationException | LinkageError incompatible) {
            // Optional SFM versions may change their gun's external index. The interface stores its own label.
        }
    }
}
