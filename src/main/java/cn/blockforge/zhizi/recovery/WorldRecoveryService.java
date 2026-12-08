package cn.blockforge.zhizi.recovery;

import cn.blockforge.zhizi.ae.AEPowerLedger;
import cn.blockforge.zhizi.blockentity.DispatcherBlockEntity;
import cn.blockforge.zhizi.logic.AeKeyJsonCodec;
import cn.blockforge.zhizi.logic.EvalResult;
import cn.blockforge.zhizi.logic.JsonProgramCodec;
import cn.blockforge.zhizi.logic.Program;
import cn.blockforge.zhizi.logic.ProgramRepository;
import cn.blockforge.zhizi.membership.MembershipRuntime;
import cn.blockforge.zhizi.transfer.RecoverySavedData;
import cn.blockforge.zhizi.transfer.RecoveryStore;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * Server world entry point, using ONLY the existing two balance authorities and record SavedData.
 * Root calls seal after stopping runtime/output leases/sessions, before removing membership;
 * root attaches the returned IDs/program staging to the new BE synchronously after a claim.
 * This class does not migrate interface claims/modes or authorize an old source/new resource target.
 */
public final class WorldRecoveryService {
    private WorldRecoveryService() { }
    public record SealResult(String code, CoreRecordStore.Token token) {
        public boolean success() { return token != null; }
    }
    public record ClaimResult(String code, Attachment attachment) {
        public boolean success() { return attachment != null; }
    }
    /**
     * IDs are already assigned to this new host. Root still must install the BE references.
     * originalRaw is evidence, NEVER pass it directly to ProgramRepository.load (it may enable).
     * disabledRaw is a supported-schema disabled staging representation; unsupported/malformed
     * bytes remain solely in the assigned record, with empty executable staging until owner repair.
     */
    public record Attachment(UUID recordId, UUID owner, UUID dispatcher, UUID instance,
                             UUID resourceLedgerId, UUID aeLedgerId, byte[] originalRaw,
                             long programRevision, byte[] disabledRaw, String programStatus) {
        public Attachment { originalRaw = originalRaw.clone(); disabledRaw = disabledRaw.clone(); }
        @Override public byte[] originalRaw() { return originalRaw.clone(); }
        @Override public byte[] disabledRaw() { return disabledRaw.clone(); }
        public boolean programEnabled() { return false; }
    }
    /** Owner-safe list data: no raw bytes, ledger balances, or other players' records. */
    public record Summary(UUID recordId, UUID nonce, UUID oldDispatcher, long programRevision, int originalBytes) { }

    private static ServerLevel server(DispatcherBlockEntity host) {
        if (host == null || !(host.getLevel() instanceof ServerLevel level)) return null;
        if (!level.getServer().isSameThread()) throw new IllegalStateException("SERVER_THREAD_REQUIRED");
        if (host.isRemoved() || !level.hasChunkAt(host.getBlockPos()) || level.getBlockEntity(host.getBlockPos()) != host) return null;
        return level;
    }
    private static boolean ownerHost(DispatcherBlockEntity host, UUID actor) {
        return actor != null && actor.equals(host.ownerId().orElse(null)) && MembershipRuntime.certified(host);
    }
    private static boolean localActor(ServerPlayer actor, DispatcherBlockEntity host) {
        if (actor == null || server(host) == null || actor.serverLevel() != host.getLevel()
            || !actor.isAlive() || actor.isSpectator()) return false;
        var p = host.getBlockPos();
        return actor.distanceToSqr(p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5) <= 64;
    }
    private static boolean sameSource(RecoveryStore.Binding resource, CoreRecordStore.Record row) {
        return resource != null && resource.dispatcher().equals(row.oldDispatcher())
            && resource.instance().equals(row.oldInstance()) && row.owner().equals(resource.owner())
            && row.aeLedgerId().equals(resource.powerLedgerId());
    }

    /** Reliable removal hook, including repeated hook calls. Source may be busy; claim then waits. */
    public static SealResult seal(DispatcherBlockEntity host) {
        var level = server(host);
        if (level == null || !ownerHost(host, host.ownerId().orElse(null))) return new SealResult("SOURCE_UNAVAILABLE", null);
        var records = RecoveryRecordSavedData.get(level); var resources = RecoverySavedData.get(level);
        if (!records.writable() || !resources.writable()) return new SealResult("RECOVERY_AUTHORITY_DISABLED", null);
        var raw = host.programs().raw(); long revision = host.programs().revision();
        if (raw.length > CoreRecordStore.MAX_RAW_BYTES || revision < 0) return new SealResult("PROGRAM_LIMIT_OR_REVISION", null);
        var core = records.core(); var store = resources.core(); var power = AEPowerLedger.get(level);
        UUID owner = host.ownerId().orElseThrow(), resourceId = host.resourceLedgerId().orElse(null);
        RecoveryStore.Binding binding = resourceId == null ? null : store.binding(resourceId);
        if (resourceId != null && !store.canSeal(resourceId, host.dispatcherId(), host.instanceId(), owner))
            return new SealResult("RESOURCE_BINDING_MISMATCH", null);
        UUID powerId = host.powerLedgerId().orElse(binding == null ? null : binding.powerLedgerId());
        if (powerId != null && !power.canSeal(powerId, owner, host.dispatcherId(), host.instanceId()))
            return new SealResult("AE_BINDING_MISMATCH", null);
        if (binding != null && binding.powerLedgerId() != null && !binding.powerLedgerId().equals(powerId))
            return new SealResult("AE_RESOURCE_REFERENCE_MISMATCH", null);
        var existing = resourceId == null ? null : core.openResource(resourceId);
        if (existing != null) {
            var sealedPower = power.binding(existing.aeLedgerId());
            if (!sameSource(binding, existing) || !binding.sealed() || !existing.nonce().equals(binding.nonce())
                || sealedPower == null || !sealedPower.sealed())
                return new SealResult("EXISTING_RECORD_MISMATCH", null);
            return new SealResult("ALREADY_SEALED", existing.token());
        }
        if (core.state().records().size() >= CoreRecordStore.MAX_RECORDS) return new SealResult("RECORD_LIMIT", null);
        // Missing ledgers are empty allocations only. No provider or resource action occurs here.
        if (powerId == null) powerId = power.create(host);
        if (resourceId == null) resourceId = store.create(host.dispatcherId(), host.instanceId(), owner);
        if (!core.canCreate(resourceId, powerId, raw.length, revision)) return new SealResult("RECORD_REFERENCE_CONFLICT", null);
        if (store.powerLedger(resourceId) == null) store.attachPower(resourceId, powerId);
        UUID nonce = store.seal(resourceId, host.dispatcherId(), host.instanceId());
        power.seal(powerId, host);
        var token = core.createRaw(owner, nonce, resourceId, powerId, host.dispatcherId(), host.instanceId(), raw, revision);
        return new SealResult("SEALED", token);
    }

    public static ClaimResult claim(ServerPlayer actor, DispatcherBlockEntity host, CoreRecordStore.Token token) {
        if (!localActor(actor, host)) return new ClaimResult("ACTOR_OR_DISTANCE", null);
        return claimTrusted(host, actor.getUUID(), token);
    }
    /**
     * For the server management service/GT only: caller has checked its live menu/session/anchor.
     * actor is a server-authenticated UUID, never one taken from a client payload as authority.
     */
    public static ClaimResult claimTrusted(DispatcherBlockEntity host, UUID actor, CoreRecordStore.Token token) {
        var level = server(host);
        if (level == null || !ownerHost(host, actor) || token == null || !actor.equals(token.owner()))
            return new ClaimResult("OWNER_OR_HOST", null);
        var records = RecoveryRecordSavedData.get(level); var resources = RecoverySavedData.get(level);
        if (!records.writable() || !resources.writable()) return new ClaimResult("RECOVERY_AUTHORITY_DISABLED", null);
        var core = records.core(); var row = core.view(token.recordId(), actor);
        if (row == null || row.consumed() || !row.nonce().equals(token.nonce())) return new ClaimResult("STALE_OR_UNKNOWN_TOKEN", null);
        var store = resources.core(); var power = AEPowerLedger.get(level);
        ProgramRepository targetProgram = host.programs();
        var binding = new AEPowerLedger.HostBinding(host.dispatcherId(), host.instanceId(), actor);
        // Codec work happens before the critical section, never between ledger assignments.
        var attachment = attachment(level, row, host);
        boolean claimed = core.claim(token, actor, host.dispatcherId(), host.instanceId(), List.of(
            () -> emptyTarget(host, actor, targetProgram, store, power),
            () -> sameSource(store.binding(row.resourceLedgerId()), row)
                && store.canClaim(row.resourceLedgerId(), row.nonce(), actor),
            () -> power.canClaim(row.aeLedgerId(), actor, row.oldDispatcher(), row.oldInstance())), () -> {
                // Both checks again before the FIRST write; only final classes/SavedData.setDirty
                // and simple field assignments follow. No provider/world/event callbacks are run.
                if (!sameSource(store.binding(row.resourceLedgerId()), row)
                    || !store.canClaim(row.resourceLedgerId(), row.nonce(), actor)
                    || !power.canClaim(row.aeLedgerId(), actor, row.oldDispatcher(), row.oldInstance()))
                    throw new IllegalStateException("RECOVERY_PREFLIGHT_CHANGED");
                if (!power.claim(row.aeLedgerId(), actor, row.oldDispatcher(), row.oldInstance(), binding))
                    throw new IllegalStateException("RECOVERY_AE_COMMIT_INVARIANT");
                if (!store.claim(row.resourceLedgerId(), row.nonce(), actor, binding.dispatcher(), binding.instance()))
                    throw new IllegalStateException("RECOVERY_RESOURCE_COMMIT_INVARIANT");
            });
        return claimed ? new ClaimResult("CLAIMED_ATTACH_REQUIRED", attachment) : new ClaimResult("PREFLIGHT_REJECTED", null);
    }
    private static boolean emptyTarget(DispatcherBlockEntity host, UUID owner, ProgramRepository program,
                                       RecoveryStore store, AEPowerLedger power) {
        if (!ownerHost(host, owner) || program.revision() != 0 || program.raw().length != 0 || program.enabled()) return false;
        UUID resource = host.resourceLedgerId().orElse(null), ae = host.powerLedgerId().orElse(null);
        if (resource != null && !store.emptyForHost(resource, host.dispatcherId(), host.instanceId(), owner)) return false;
        if (ae != null && !power.emptyForHost(ae, host.dispatcherId(), host.instanceId(), owner)) return false;
        if (resource != null) {
            UUID attachedPower = store.powerLedger(resource);
            if (attachedPower != null && !Objects.equals(attachedPower, ae)) return false;
        }
        return true;
    }

    /** Lost token follows exactly the same owner/nonce and dual-ledger checks as an item token. */
    public static ClaimResult claimOrphanTrusted(DispatcherBlockEntity host, UUID actor, UUID recordId, UUID expectedNonce) {
        if (actor == null || recordId == null || expectedNonce == null) return new ClaimResult("INVALID_REFERENCE", null);
        return claimTrusted(host, actor, new CoreRecordStore.Token(recordId, actor, expectedNonce));
    }
    public static List<Summary> pageTrusted(DispatcherBlockEntity host, UUID actor, int page) {
        var level = server(host);
        if (level == null || !ownerHost(host, actor)) return List.of();
        var data = RecoveryRecordSavedData.get(level);
        if (!data.writable()) return List.of();
        var result = new ArrayList<Summary>();
        for (var row : data.core().page(actor, page)) result.add(new Summary(row.id(), row.nonce(), row.oldDispatcher(),
            row.programRevision(), row.originalRaw().length));
        return List.copyOf(result);
    }
    /** Retry only an unfinished attachment on the SAME assigned live host with no program.
     * Never roll back later owner edits by reinstalling an old recovery snapshot. */
    public static Optional<Attachment> assignedAttachmentTrusted(DispatcherBlockEntity host, UUID actor) {
        var level = server(host);
        if (level == null || !ownerHost(host, actor)) return Optional.empty();
        var program = host.programs();
        if (program.revision() != 0 || program.raw().length != 0 || program.enabled()) return Optional.empty();
        var data = RecoveryRecordSavedData.get(level); var resources = RecoverySavedData.get(level);
        if (!data.writable() || !resources.writable()) return Optional.empty();
        var row = data.core().assigned(host.dispatcherId(), host.instanceId(), actor);
        if (row == null || !resources.core().matches(row.resourceLedgerId(), host.dispatcherId(), host.instanceId())) return Optional.empty();
        var resource = resources.core().binding(row.resourceLedgerId());
        if (resource.busy() || !actor.equals(resource.owner()) || !row.aeLedgerId().equals(resource.powerLedgerId())) return Optional.empty();
        var powerStore = AEPowerLedger.get(level); var power = powerStore.binding(row.aeLedgerId());
        if (power == null || power.sealed() || power.busy() || !actor.equals(power.owner()) || !host.dispatcherId().equals(power.dispatcher())
            || !host.instanceId().equals(power.instance())) return Optional.empty();
        UUID currentResource = host.resourceLedgerId().orElse(null), currentPower = host.powerLedgerId().orElse(null);
        if (currentResource != null && !currentResource.equals(row.resourceLedgerId())
            && !resources.core().emptyForHost(currentResource, host.dispatcherId(), host.instanceId(), actor)) return Optional.empty();
        if (currentPower != null && !currentPower.equals(row.aeLedgerId())
            && !powerStore.emptyForHost(currentPower, host.dispatcherId(), host.instanceId(), actor)) return Optional.empty();
        return Optional.of(attachment(level, row, host));
    }
    private static Attachment attachment(ServerLevel level, CoreRecordStore.Record row, DispatcherBlockEntity host) {
        byte[] disabled = new byte[0]; String status = "PRESERVED_DISABLED_RAW";
        try {
            var codec = new cn.blockforge.zhizi.ae.DispatcherProgramCodec(new JsonProgramCodec(new AeKeyJsonCodec(level.registryAccess())));
            var decoded = codec.decode(row.originalRaw());
            if (decoded.result() instanceof EvalResult.Known<Program> known) {
                Program old = known.value();
                if (old.revision() == row.programRevision()) {
                    var staged = new Program(old.schemaVersion(), old.programId(), old.revision(), false, old.variables(), old.rules(), old.workspace());
                    byte[] encoded = codec.encode(staged);
                    if (encoded.length <= CoreRecordStore.MAX_RAW_BYTES) { disabled = encoded; status = "DISABLED_REVIEW_REQUIRED"; }
                }
            }
        } catch (RuntimeException ex) { /* Original bytes remain in SavedData regardless of decode outcome. */ }
        return new Attachment(row.id(), row.owner(), host.dispatcherId(), host.instanceId(), row.resourceLedgerId(),
            row.aeLedgerId(), row.originalRaw(), row.programRevision(), disabled, status);
    }
}
