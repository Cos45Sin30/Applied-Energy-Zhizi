package cn.blockforge.zhizi.recovery;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/**
 * Pure record/nonce core owned by RecoveryRecordSavedData. Balances remain in the two original
 * world ledgers. Mutators are trusted server-thread API, not a packet or capability interface.
 */
public final class CoreRecordStore {
    public static final int SCHEMA = 1, MAX_RECORDS = 16384, PAGE_SIZE = 32, MAX_RAW_BYTES = 65536;

    /** The entire token payload. Never add amounts, program bytes or target authorization. */
    public record Token(UUID recordId, UUID owner, UUID nonce) {
        public Token { required(recordId); required(owner); required(nonce); }
    }

    /** Original raw is immutable evidence; programEnabled is always false, independently of raw. */
    public record Record(UUID id, UUID owner, UUID nonce, UUID resourceLedgerId, UUID aeLedgerId,
                         UUID oldDispatcher, UUID oldInstance, byte[] originalRaw, long programRevision,
                         boolean consumed, UUID claimedDispatcher, UUID claimedInstance) {
        public Record {
            required(id); required(owner); required(nonce); required(resourceLedgerId); required(aeLedgerId);
            required(oldDispatcher); required(oldInstance);
            if (originalRaw == null || originalRaw.length > MAX_RAW_BYTES || programRevision < 0)
                throw new IllegalArgumentException("RECOVERY_PROGRAM_LIMIT_OR_REVISION");
            if (consumed != (claimedDispatcher != null && claimedInstance != null)
                || !consumed && (claimedDispatcher != null || claimedInstance != null)
                || consumed && (oldDispatcher.equals(claimedDispatcher) || oldInstance.equals(claimedInstance)))
                throw new IllegalArgumentException("INVALID_RECOVERY_TOMBSTONE");
            originalRaw = originalRaw.clone();
        }
        @Override public byte[] originalRaw() { return originalRaw.clone(); }
        public String programRaw() { return new String(originalRaw, StandardCharsets.UTF_8); }
        public boolean programEnabled() { return false; }
        public Token token() { return new Token(id, owner, nonce); }
        private Record assigned(UUID dispatcher, UUID instance) {
            return new Record(id, owner, nonce, resourceLedgerId, aeLedgerId, oldDispatcher, oldInstance,
                originalRaw, programRevision, true, dispatcher, instance);
        }
    }
    public record State(int schema, List<Record> records) {
        public State { records = List.copyOf(records); }
    }
    private record Host(UUID dispatcher, UUID instance) { }
    private final Map<UUID, Record> records = new LinkedHashMap<>();
    private final Map<UUID, UUID> openResources = new HashMap<>(), openPower = new HashMap<>();
    private final Map<Host, UUID> assignments = new HashMap<>();
    private Runnable changed = () -> {};
    private boolean busy;
    private static void required(UUID value) {
        if (value == null) throw new IllegalArgumentException("MISSING_RECOVERY_UUID");
    }
    public CoreRecordStore() { }
    public void onChange(Runnable changed) { this.changed = Objects.requireNonNull(changed); }

    public boolean canCreate(UUID resource, UUID ae, int rawBytes, long revision) {
        return !busy && resource != null && ae != null && rawBytes >= 0 && rawBytes <= MAX_RAW_BYTES
            && revision >= 0 && records.size() < MAX_RECORDS
            && !openResources.containsKey(resource) && !openPower.containsKey(ae);
    }
    public Token create(UUID owner, UUID nonce, UUID resource, UUID ae, UUID dispatcher, UUID instance,
                        String raw, long revision) {
        if (raw == null) throw new IllegalArgumentException("MISSING_RECOVERY_RAW");
        return createRaw(owner, nonce, resource, ae, dispatcher, instance, raw.getBytes(StandardCharsets.UTF_8), revision);
    }
    public Token createRaw(UUID owner, UUID nonce, UUID resource, UUID ae, UUID dispatcher, UUID instance,
                           byte[] raw, long revision) {
        if (busy) throw new IllegalStateException("RECOVERY_BUSY");
        if (records.size() >= MAX_RECORDS) throw new IllegalStateException("RECOVERY_RECORD_LIMIT");
        if (raw == null || !canCreate(resource, ae, raw.length, revision))
            throw new IllegalArgumentException("RECOVERY_DUPLICATE_OR_PROGRAM_LIMIT");
        UUID id;
        do { id = UUID.randomUUID(); } while (records.containsKey(id));
        var row = new Record(id, owner, nonce, resource, ae, dispatcher, instance, raw, revision, false, null, null);
        records.put(id, row); openResources.put(resource, id); openPower.put(ae, id); changed.run();
        return row.token();
    }
    public Record view(UUID id, UUID actor) {
        var row = records.get(id);
        return row != null && row.owner().equals(actor) ? row : null;
    }
    public List<Record> page(UUID actor, int page) {
        if (page < 0) throw new IllegalArgumentException("INVALID_RECOVERY_PAGE");
        if (actor == null) return List.of();
        long start = (long) page * PAGE_SIZE;
        if (start >= MAX_RECORDS) return List.of();
        var result = new ArrayList<Record>(); long skipped = 0;
        for (var row : records.values()) {
            if (row.consumed() || !actor.equals(row.owner())) continue;
            if (skipped++ < start) continue;
            result.add(row); if (result.size() == PAGE_SIZE) break;
        }
        return List.copyOf(result);
    }
    /** Trusted server lookup for idempotent seal; no owner-facing enumeration bypass. */
    Record openResource(UUID resource) { return records.get(openResources.get(resource)); }
    public Record assigned(UUID dispatcher, UUID instance, UUID actor) {
        UUID id = assignments.get(new Host(dispatcher, instance));
        return id == null ? null : view(id, actor);
    }

    /**
     * ALL preflights run before the sole trusted commit. Production supplies only its own ledger
     * metadata checks and in-memory assignments, never providers, IGrid, menus or plugin callbacks.
     * A thrown commit consumes fail-closed, since replay after a partial trusted commit is unsafe.
     * This guards synchronous reentry, not multi-thread access or arbitrary disk-crash atomicity.
     */
    public boolean claim(Token token, UUID actor, UUID dispatcher, UUID instance,
                         List<BooleanSupplier> preflight, Runnable trustedCommit) {
        if (busy || token == null || actor == null || dispatcher == null || instance == null
            || preflight == null || preflight.isEmpty() || preflight.size() > 8 || trustedCommit == null) return false;
        var row = view(token.recordId(), actor);
        if (row == null || row.consumed() || !actor.equals(token.owner()) || !row.nonce().equals(token.nonce())
            || dispatcher.equals(row.oldDispatcher()) || instance.equals(row.oldInstance())
            || assignments.containsKey(new Host(dispatcher, instance))) return false;
        // Copy before entering the critical section; a mutable caller list is not an authority.
        List<BooleanSupplier> checks = List.copyOf(preflight);
        busy = true;
        try {
            for (var check : checks) if (!check.getAsBoolean()) return false;
            var consumed = row.assigned(dispatcher, instance);
            // Tombstone first in memory: even a programming error during commit cannot revive nonce.
            records.put(row.id(), consumed);
            openResources.remove(row.resourceLedgerId()); openPower.remove(row.aeLedgerId());
            assignments.put(new Host(dispatcher, instance), row.id());
            try { trustedCommit.run(); } finally { changed.run(); }
            return true;
        } finally { busy = false; }
    }
    public State state() { return new State(SCHEMA, new ArrayList<>(records.values())); }
    public static CoreRecordStore restore(State state) {
        if (state == null || state.schema() != SCHEMA || state.records().size() > MAX_RECORDS)
            throw new IllegalArgumentException("RECOVERY_RECORD_SCHEMA_OR_LIMIT");
        var core = new CoreRecordStore();
        for (var row : state.records()) {
            Objects.requireNonNull(row);
            if (core.records.putIfAbsent(row.id(), row) != null) throw new IllegalArgumentException("DUPLICATE_RECOVERY_RECORD");
            if (row.consumed()) {
                if (core.assignments.putIfAbsent(new Host(row.claimedDispatcher(), row.claimedInstance()), row.id()) != null)
                    throw new IllegalArgumentException("DUPLICATE_RECOVERY_HOST");
            } else if (core.openResources.putIfAbsent(row.resourceLedgerId(), row.id()) != null
                || core.openPower.putIfAbsent(row.aeLedgerId(), row.id()) != null)
                throw new IllegalArgumentException("DUPLICATE_OPEN_RECOVERY_LEDGER");
        }
        return core;
    }
}
