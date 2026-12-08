package cn.blockforge.zhizi.computer.core;

import java.util.*;

/** Server-thread authority, independent of Minecraft, AE, registries and bootstrap. */
public final class ComputerStore {
    public static final int MAX_DOMAINS = 4096, MAX_VOLUMES = 8192, MAX_TYPES = 16384,
            MAX_TASKS = 256, MAX_TOTAL_TASKS = 8192, MAX_TOTAL_ENTRIES = 8192, MAX_OPERATIONS = 1024, MAX_TEXT = 512;
    public enum Code { OK, HOST_CONFLICT, DOMAIN_DENIED, STALE_REVISION, CAPACITY_FULL,
        VOLUME_BUSY, INVALID_PROFILE, INSUFFICIENT_MEMORY, INVALID_COMMAND, ALREADY_OWNED, NO_HOST }
    public record Answer<T>(Code code, T value) {
        public boolean ok() { return code == Code.OK || code == Code.ALREADY_OWNED; }
    }
    public record Entry(String type, String category, String name, String icon, long revision,
            String source, String hash, String payload, UUID owner) {
        public Entry {
            text(type); text(category); text(name); text(icon); text(source); text(hash); text(payload);
            Objects.requireNonNull(owner); if (revision < 0) throw new IllegalArgumentException("revision");
            if (!Set.of("KNOWLEDGE", "SOFTWARE", "SCORE", "LOGIC").contains(category)) throw new IllegalArgumentException("category");
            for (var id : List.of(type, icon, source, payload)) if (!id.matches("[a-z0-9_.-]+:[a-z0-9/._-]+"))
                throw new IllegalArgumentException("resource id");
        }
    }
    public record Host(UUID host, UUID computer, UUID owner, String location, long generation, boolean quarantined) {}
    public record Volume(UUID id, String profile, int capacity, long generation, UUID owner,
            UUID computer, boolean quarantined, List<Entry> entries) {
        public Volume { entries = List.copyOf(entries); }
    }
    public record Domain(UUID id, UUID owner, long revision, boolean quarantined) {}
    public record Task(UUID id, UUID computer, UUID endpoint, String type, UUID operation,
            int ru, String state, long work, long duration, long nextDue) {}
    public record CompletedOperation(UUID computer, UUID operation, String type, Entry entry) {}
    public record Snapshot(List<Host> hosts, List<Domain> domains, List<Volume> volumes,
            List<Task> tasks, List<CompletedOperation> operations) {}
    public record Lease(UUID volume, UUID host, UUID registration, int slot) {}
    public record Ticket(UUID token, UUID computer, String type, UUID operation, UUID volume,
            long revision, long mountEpoch) {}
    public record Inventory(int capacity, int types, int reservedTypes, int memoryRU, int usedRU,
            int compute, long revision, long mountEpoch, Set<String> features) {}
    private record Presence(UUID host, String location) {}
    private record Hardware(int memory, int compute, Set<String> features) {}
    private final Map<UUID, Host> hosts = new LinkedHashMap<>();
    private final Map<UUID, Domain> domains = new LinkedHashMap<>();
    private final Map<UUID, Volume> volumes = new LinkedHashMap<>();
    private final Map<UUID, Task> tasks = new LinkedHashMap<>();
    private final LinkedHashMap<String, CompletedOperation> operations = new LinkedHashMap<>();
    private final Map<UUID, Presence> presence = new LinkedHashMap<>();
    private final Map<UUID, Lease> leases = new LinkedHashMap<>();
    private final Map<UUID, Ticket> tickets = new LinkedHashMap<>();
    private final Map<UUID, Hardware> hardware = new HashMap<>();
    private final Map<UUID, Long> mountEpochs = new HashMap<>();
    private final Runnable dirty;
    public ComputerStore() { this(() -> {}); }
    public ComputerStore(Runnable dirty) { this.dirty = Objects.requireNonNull(dirty); }
    private static void text(String value) {
        if (value == null || value.length() > MAX_TEXT) throw new IllegalArgumentException("bounded text");
    }
    private static <T> Answer<T> answer(Code code, T value) { return new Answer<>(code, value); }
    private static String opKey(UUID computer, UUID operation) { return computer + "/" + operation; }
    public Optional<Host> host(UUID id) { return Optional.ofNullable(hosts.get(id)); }
    public Optional<Domain> domain(UUID id) { return Optional.ofNullable(domains.get(id)); }
    public Optional<Volume> volume(UUID id) { return Optional.ofNullable(volumes.get(id)); }
    public long epoch(UUID computer) { return mountEpochs.getOrDefault(computer, 0L); }
    public void invalidateMount(UUID computer) { changedMount(computer); }
    public void retainLeases(UUID host, UUID registration, Set<UUID> installed) {
        boolean removed = leases.values().removeIf(l -> l.host().equals(host) && l.registration().equals(registration)
                && !installed.contains(l.volume()));
        if (removed) { var h = hosts.get(host); changedMount(h.computer()); pause(h.computer()); }
    }
    private void changedMount(UUID computer) {
        mountEpochs.merge(computer, 1L, Math::addExact);
        tickets.values().removeIf(t -> t.computer().equals(computer)); dirty.run();
    }
    public boolean allowed(UUID computer, UUID actor) {
        var d = domains.get(computer); return d != null && !d.quarantined() && d.owner().equals(actor);
    }
    public boolean conflict(UUID computer) {
        var d = domains.get(computer); return d != null && d.quarantined();
    }
    public Answer<Host> register(UUID host, UUID computer, UUID owner, String location,
            long generation, UUID registration) {
        Objects.requireNonNull(host); Objects.requireNonNull(computer); Objects.requireNonNull(owner);
        Objects.requireNonNull(registration); text(location);
        if (generation < 0) return answer(Code.STALE_REVISION, null);
        Host old = hosts.get(host);
        if (old == null) {
            if (hosts.size() >= MAX_DOMAINS || (!domains.containsKey(computer) && domains.size() >= MAX_DOMAINS))
                return answer(Code.CAPACITY_FULL, null);
            if (domains.containsKey(computer) && !domains.get(computer).owner().equals(owner))
                return answer(Code.DOMAIN_DENIED, null);
            old = new Host(host, computer, owner, location, generation, false); hosts.put(host, old);
            domains.putIfAbsent(computer, new Domain(computer, owner, 0, false)); dirty.run();
        }
        if (!old.owner().equals(owner) || !old.computer().equals(computer) || old.generation() != generation)
            return answer(Code.DOMAIN_DENIED, null);
        boolean duplicate = !old.location().equals(location) || presence.entrySet().stream()
                .anyMatch(e -> !e.getKey().equals(registration) && e.getValue().host().equals(host));
        presence.put(registration, new Presence(host, location));
        boolean secondHost = presence.values().stream().map(p -> hosts.get(p.host()))
                .anyMatch(h -> h != null && h.computer().equals(computer) && !h.host().equals(host));
        if (duplicate || secondHost) quarantine(computer);
        return answer(conflict(computer) ? Code.HOST_CONFLICT : Code.OK, hosts.get(host));
    }
    private void quarantine(UUID computer) {
        var d = domains.get(computer); if (d == null) return;
        domains.put(computer, new Domain(d.id(), d.owner(), d.revision(), true));
        hosts.replaceAll((id, h) -> h.computer().equals(computer)
                ? new Host(h.host(), h.computer(), h.owner(), h.location(), h.generation(), true) : h);
        changedMount(computer); pause(computer); dirty.run();
    }
    public void unregister(UUID registration) {
        var p = presence.remove(registration); if (p == null) return;
        var h = hosts.get(p.host()); leases.values().removeIf(l -> l.registration().equals(registration));
        hardware.remove(p.host()); changedMount(h.computer()); pause(h.computer());
    }
    /** Only the live registration at the recorded location may seal a host; unload must never call this. */
    public Answer<Host> seal(UUID host, UUID registration, String location) {
        var h = hosts.get(host); var p = presence.get(registration);
        if (h == null || p == null || !p.host().equals(host) || !h.location().equals(location)
                || !p.location().equals(location)) return answer(Code.DOMAIN_DENIED, null);
        for (var t : List.copyOf(tasks.values())) if (t.computer().equals(h.computer()) && retainsRU(t.state())) stop(t.id(), h.owner());
        unregister(registration);
        var sealed = new Host(host, h.computer(), h.owner(), "removed:" + location, Math.addExact(h.generation(), 1), h.quarantined());
        hosts.put(host, sealed); dirty.run(); return answer(Code.OK, sealed);
    }
    public Answer<Host> recover(UUID host, UUID computer, UUID actor, long generation, String location, UUID registration) {
        var h = hosts.get(host);
        if (h == null || !h.computer().equals(computer) || !h.owner().equals(actor) || h.generation() != generation
                || !h.location().startsWith("removed:") || conflict(computer)
                || presence.values().stream().anyMatch(p -> p.host().equals(host))) return answer(Code.DOMAIN_DENIED, null);
        text(location);
        var recovered = new Host(host, computer, actor, location, Math.addExact(generation, 1), false);
        hosts.put(host, recovered); dirty.run();
        return register(host, computer, actor, location, recovered.generation(), registration);
    }
    public boolean present(UUID host, UUID registration) {
        var p = presence.get(registration); return p != null && p.host().equals(host);
    }
    public Answer<Volume> createVolume(UUID owner, String profile, int capacity) {
        text(profile);
        if (capacity <= 0 || capacity > MAX_TYPES) return answer(Code.INVALID_PROFILE, null);
        if (volumes.size() >= MAX_VOLUMES) return answer(Code.CAPACITY_FULL, null);
        var v = new Volume(UUID.randomUUID(), profile, capacity, 0, owner, null, false, List.of());
        volumes.put(v.id(), v); dirty.run(); return answer(Code.OK, v);
    }
    public Answer<Volume> mount(UUID host, UUID registration, int slot, UUID volume, String profile, long generation) {
        var h = hosts.get(host); var v = volumes.get(volume);
        if (h == null || !present(host, registration)) return answer(Code.NO_HOST, null);
        if (!allowed(h.computer(), h.owner())) return answer(Code.HOST_CONFLICT, null);
        if (v == null || !v.profile().equals(profile) || v.generation() != generation)
            return answer(Code.INVALID_PROFILE, null);
        if (!v.owner().equals(h.owner()) || (v.computer() != null && !v.computer().equals(h.computer())))
            return answer(Code.DOMAIN_DENIED, null);
        if (v.quarantined()) return answer(Code.VOLUME_BUSY, null);
        var existing = leases.get(volume); var next = new Lease(volume, host, registration, slot);
        if (existing != null && !existing.equals(next)) {
            volumes.put(volume, new Volume(v.id(), v.profile(), v.capacity(), v.generation(), v.owner(), v.computer(), true, v.entries()));
            leases.remove(volume); changedMount(h.computer()); pause(h.computer()); return answer(Code.VOLUME_BUSY, null);
        }
        if (existing == null) {
            if (v.computer() == null) {
                v = new Volume(v.id(), v.profile(), v.capacity(), v.generation(), v.owner(), h.computer(), false, v.entries());
                volumes.put(volume, v);
            }
            leases.put(volume, next); changedMount(h.computer());
        }
        return answer(Code.OK, v);
    }
    public Code canUnmount(UUID host, UUID volume) {
        var h = hosts.get(host); if (h == null) return Code.NO_HOST;
        if (usedRU(h.computer()) != 0 || tickets.values().stream().anyMatch(t -> t.computer().equals(h.computer())))
            return Code.VOLUME_BUSY;
        var l = leases.get(volume); return l == null || l.host().equals(host) ? Code.OK : Code.VOLUME_BUSY;
    }
    public Code unmount(UUID host, UUID volume) {
        Code c = canUnmount(host, volume); if (c != Code.OK) return c;
        var l = leases.remove(volume); if (l != null) changedMount(hosts.get(host).computer()); return Code.OK;
    }
    public Code configure(UUID host, int memory, int compute, Set<String> features) {
        var h = hosts.get(host); if (h == null) return Code.NO_HOST;
        if (memory < usedRU(h.computer())) return Code.INSUFFICIENT_MEMORY;
        var next = new Hardware(memory, compute, Set.copyOf(features));
        if (!next.equals(hardware.put(host, next))) changedMount(h.computer()); return Code.OK;
    }
    public int usedRU(UUID computer) {
        return tasks.values().stream().filter(t -> t.computer().equals(computer) && retainsRU(t.state())).mapToInt(Task::ru).sum();
    }
    private static boolean retainsRU(String state) { return Set.of("STARTING", "RUNNING", "PAUSED").contains(state); }
    private List<Volume> mounted(UUID computer) {
        var out = new ArrayList<Volume>();
        for (var l : leases.values()) {
            var h = hosts.get(l.host()); var v = volumes.get(l.volume());
            if (h != null && h.computer().equals(computer) && v != null && !v.quarantined()) out.add(v);
        }
        return out;
    }
    public List<Entry> entries(UUID computer) {
        var union = new TreeMap<String, Entry>();
        for (var v : mounted(computer)) for (var e : v.entries())
            union.merge(e.type(), e, (a, b) -> a.revision() >= b.revision() ? a : b);
        return List.copyOf(union.values());
    }
    public Optional<Entry> entry(UUID computer, String type) { return entries(computer).stream().filter(e -> e.type().equals(type)).findFirst(); }
    public Inventory inventory(UUID computer) {
        var d = domains.get(computer); var h = hosts.values().stream().filter(v -> v.computer().equals(computer))
                .map(v -> hardware.get(v.host())).filter(Objects::nonNull).findFirst().orElse(new Hardware(0, 0, Set.of()));
        return new Inventory(mounted(computer).stream().mapToInt(Volume::capacity).sum(), entries(computer).size(),
                (int) tickets.values().stream().filter(t -> t.computer().equals(computer) && entry(computer, t.type()).isEmpty())
                        .map(Ticket::type).distinct().count(), h.memory(), usedRU(computer), h.compute(),
                d == null ? 0 : d.revision(), epoch(computer), h.features());
    }
    public Answer<Ticket> reserve(UUID computer, UUID actor, String type, UUID operation) {
        text(type);
        if (!allowed(computer, actor)) return answer(conflict(computer) ? Code.HOST_CONFLICT : Code.DOMAIN_DENIED, null);
        for (var t : tickets.values()) if (t.computer().equals(computer) && t.operation().equals(operation))
            return answer(t.type().equals(type) ? Code.OK : Code.INVALID_COMMAND, t);
        var done = operations.get(opKey(computer, operation));
        if (done != null && !done.type().equals(type)) return answer(Code.INVALID_COMMAND, null);
        if (tickets.size() >= MAX_DOMAINS * 4) return answer(Code.CAPACITY_FULL, null);
        Optional<Entry> owned = entry(computer, type); Volume target = null;
        for (var v : mounted(computer)) {
            if (owned.isPresent()) {
                if (v.entries().stream().anyMatch(e -> e.type().equals(type))) { target = v; break; }
                continue;
            }
            long reserved = tickets.values().stream().filter(t -> t.volume().equals(v.id()))
                    .filter(t -> v.entries().stream().noneMatch(e -> e.type().equals(t.type())))
                    .map(Ticket::type).distinct().count();
            boolean sameType = tickets.values().stream().anyMatch(t -> t.volume().equals(v.id()) && t.type().equals(type));
            if (v.entries().size() + reserved < v.capacity() || sameType) { target = v; break; }
        }
        if (target == null) return answer(Code.CAPACITY_FULL, null);
        var t = new Ticket(UUID.randomUUID(), computer, type, operation, target.id(), domains.get(computer).revision(), epoch(computer));
        tickets.put(t.token(), t); return answer(Code.OK, t);
    }
    public Answer<Entry> commit(UUID actor, Ticket ticket, Entry value, long expectedEntryRevision) {
        if (!allowed(ticket.computer(), actor) || !value.owner().equals(actor)) return answer(Code.DOMAIN_DENIED, null);
        var done = operations.get(opKey(ticket.computer(), ticket.operation()));
        if (done != null) return answer(done.type().equals(value.type()) ? Code.ALREADY_OWNED : Code.INVALID_COMMAND, done.entry());
        if (!ticket.equals(tickets.get(ticket.token())) || ticket.mountEpoch() != epoch(ticket.computer())
                || !ticket.type().equals(value.type())) return answer(Code.STALE_REVISION, null);
        var d = domains.get(ticket.computer());
        if (d.revision() != ticket.revision()) return answer(Code.STALE_REVISION, null);
        var old = entry(ticket.computer(), value.type());
        if ((old.isPresent() ? old.get().revision() : 0) != expectedEntryRevision) return answer(Code.STALE_REVISION, null);
        if (old.isEmpty() && volumes.values().stream().mapToInt(v -> v.entries().size()).sum() >= MAX_TOTAL_ENTRIES)
            return answer(Code.CAPACITY_FULL, null);
        var v = volumes.get(ticket.volume());
        if (v == null || v.quarantined() || !leases.containsKey(v.id())) return answer(Code.VOLUME_BUSY, null);
        var updated = new Entry(value.type(), value.category(), value.name(), value.icon(), Math.addExact(expectedEntryRevision, 1),
                value.source(), value.hash(), value.payload(), value.owner());
        var list = new ArrayList<>(v.entries()); list.removeIf(e -> e.type().equals(updated.type())); list.add(updated);
        if (list.size() > v.capacity()) return answer(Code.CAPACITY_FULL, null);
        volumes.put(v.id(), new Volume(v.id(), v.profile(), v.capacity(), v.generation(), v.owner(), v.computer(), false, list));
        domains.put(d.id(), new Domain(d.id(), d.owner(), Math.addExact(d.revision(), 1), d.quarantined()));
        operations.put(opKey(d.id(), ticket.operation()), new CompletedOperation(d.id(), ticket.operation(), value.type(), updated));
        while (operations.size() > MAX_OPERATIONS) operations.remove(operations.keySet().iterator().next());
        tickets.remove(ticket.token()); dirty.run(); return answer(Code.OK, updated);
    }
    public Optional<CompletedOperation> completed(UUID computer, UUID operation) {
        return Optional.ofNullable(operations.get(opKey(computer, operation)));
    }
    public void release(UUID token) { tickets.remove(token); }
    public void releaseOperation(UUID computer, UUID operation) {
        tickets.values().removeIf(t -> t.computer().equals(computer) && t.operation().equals(operation));
    }
    public Optional<Task> task(UUID id) { return Optional.ofNullable(tasks.get(id)); }
    public Optional<Ticket> ticket(UUID token) { return Optional.ofNullable(tickets.get(token)); }
    public Answer<Task> start(UUID computer, UUID actor, UUID endpoint, String type, UUID operation, int ru, long duration, long now) {
        if (!allowed(computer, actor)) return answer(conflict(computer) ? Code.HOST_CONFLICT : Code.DOMAIN_DENIED, null);
        text(type);
        for (var t : tasks.values()) if (t.computer().equals(computer) && t.operation().equals(operation))
            return answer(t.type().equals(type) ? Code.OK : Code.INVALID_COMMAND, t);
        if (ru <= 0 || duration <= 0 || duration > 100_000_000L) return answer(Code.INVALID_COMMAND, null);
        while (tasks.values().stream().filter(t -> t.computer().equals(computer)).count() >= MAX_TASKS) {
            var terminal = tasks.values().stream().filter(t -> t.computer().equals(computer) && !retainsRU(t.state())).findFirst();
            if (terminal.isEmpty()) return answer(Code.CAPACITY_FULL, null);
            tasks.remove(terminal.get().id());
        }
        while (tasks.size() >= MAX_TOTAL_TASKS) {
            var terminal = tasks.values().stream().filter(t -> !retainsRU(t.state())).findFirst();
            if (terminal.isEmpty()) return answer(Code.CAPACITY_FULL, null);
            tasks.remove(terminal.get().id());
        }
        if (inventory(computer).memoryRU() - usedRU(computer) < ru) return answer(Code.INSUFFICIENT_MEMORY, null);
        var t = new Task(UUID.randomUUID(), computer, endpoint, type, operation, ru, "STARTING", 0, duration, now + 20);
        tasks.put(t.id(), t); dirty.run(); return answer(Code.OK, t);
    }
    public Answer<Task> stop(UUID id, UUID actor) {
        var t = tasks.get(id); if (t == null) return answer(Code.INVALID_COMMAND, null);
        var d = domains.get(t.computer()); if (d == null || !d.owner().equals(actor)) return answer(Code.DOMAIN_DENIED, null);
        var next = new Task(t.id(), t.computer(), t.endpoint(), t.type(), t.operation(), t.ru(), "STOPPED", t.work(), t.duration(), t.nextDue());
        tasks.put(id, next); dirty.run(); return answer(Code.OK, next);
    }
    public void pause(UUID computer) {
        tasks.replaceAll((id, t) -> t.computer().equals(computer) && retainsRU(t.state())
                ? new Task(t.id(), t.computer(), t.endpoint(), t.type(), t.operation(), t.ru(), "PAUSED", t.work(), t.duration(), t.nextDue()) : t);
        dirty.run();
    }
    /** A bounded due slice; never catches up time spent offline. */
    public Optional<Task> advance(UUID id, long now, boolean fresh) {
        var t = tasks.get(id); if (t == null || !retainsRU(t.state())) return Optional.empty();
        if (!fresh) {
            if (t.state().equals("PAUSED")) return Optional.of(t);
            var paused = new Task(t.id(), t.computer(), t.endpoint(), t.type(), t.operation(), t.ru(), "PAUSED", t.work(), t.duration(), t.nextDue());
            tasks.put(id, paused); dirty.run(); return Optional.of(paused);
        }
        if (t.state().equals("PAUSED")) {
            var resumed = new Task(t.id(), t.computer(), t.endpoint(), t.type(), t.operation(), t.ru(), "RUNNING", t.work(), t.duration(), now + 20);
            tasks.put(id, resumed); dirty.run(); return Optional.of(resumed);
        }
        if (t.nextDue() > now) return Optional.of(t);
        long work = Math.min(t.duration(), t.work() + Math.min(20, t.duration() - t.work()));
        var next = new Task(t.id(), t.computer(), t.endpoint(), t.type(), t.operation(), t.ru(),
                work >= t.duration() ? "COMPLETED" : "RUNNING", work, t.duration(), now + 20);
        tasks.put(id, next); dirty.run(); return Optional.of(next);
    }
    public List<Task> tasks() { return List.copyOf(tasks.values()); }
    public Snapshot snapshot() {
        return new Snapshot(List.copyOf(hosts.values()), List.copyOf(domains.values()), List.copyOf(volumes.values()),
                List.copyOf(tasks.values()), List.copyOf(operations.values()));
    }
    public static ComputerStore restore(Snapshot s, Runnable dirty) {
        Objects.requireNonNull(s);
        if (s.hosts().size() > MAX_DOMAINS || s.domains().size() > MAX_DOMAINS || s.volumes().size() > MAX_VOLUMES
                || s.tasks().size() > MAX_TOTAL_TASKS || s.operations().size() > MAX_OPERATIONS
                || s.volumes().stream().mapToInt(v -> v.entries().size()).sum() > MAX_TOTAL_ENTRIES)
            throw new IllegalArgumentException("store bounds");
        var result = new ComputerStore(dirty);
        for (var d : s.domains()) {
            if (d.id() == null || d.owner() == null || d.revision() < 0 || result.domains.put(d.id(), d) != null) throw new IllegalArgumentException("domain");
        }
        for (var h : s.hosts()) {
            var d = result.domains.get(h.computer()); text(h.location());
            if (h.host() == null || d == null || !d.owner().equals(h.owner()) || h.generation() < 0 || result.hosts.put(h.host(), h) != null) throw new IllegalArgumentException("host");
        }
        for (var v : s.volumes()) {
            text(v.profile());
            if (v.id() == null || v.owner() == null || v.generation() < 0 || v.capacity() <= 0 || v.capacity() > MAX_TYPES
                    || v.entries().size() > v.capacity() || (v.computer() != null && !result.domains.containsKey(v.computer()))
                    || result.volumes.put(v.id(), v) != null) throw new IllegalArgumentException("volume");
            var seen = new HashSet<String>();
            for (var e : v.entries()) if (!seen.add(e.type()) || !e.owner().equals(v.owner())) throw new IllegalArgumentException("entry");
        }
        var taskCounts = new HashMap<UUID, Integer>();
        for (var t : s.tasks()) {
            text(t.type());
            if (!t.type().matches("[a-z0-9_.-]+:[a-z0-9/._-]+") || taskCounts.merge(t.computer(), 1, Integer::sum) > MAX_TASKS)
                throw new IllegalArgumentException("task bounds");
            if (!result.domains.containsKey(t.computer()) || t.id() == null || t.endpoint() == null || t.operation() == null
                    || t.ru() <= 0 || t.work() < 0 || t.duration() <= 0 || t.work() > t.duration()
                    || !Set.of("STARTING", "RUNNING", "PAUSED", "STOPPED", "COMPLETED", "CANCELLED").contains(t.state()))
                throw new IllegalArgumentException("task");
            var restored = new Task(t.id(), t.computer(), t.endpoint(), t.type(), t.operation(), t.ru(),
                    retainsRU(t.state()) ? "PAUSED" : t.state(), t.work(), t.duration(), 0);
            if (result.tasks.put(t.id(), restored) != null) throw new IllegalArgumentException("duplicate task");
        }
        for (var o : s.operations()) {
            if (!result.domains.containsKey(o.computer()) || !o.type().equals(o.entry().type())) throw new IllegalArgumentException("operation");
            result.operations.put(opKey(o.computer(), o.operation()), o);
        }
        return result;
    }
}
