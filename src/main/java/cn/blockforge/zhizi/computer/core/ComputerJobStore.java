package cn.blockforge.zhizi.computer.core;

import java.util.*;

/** Bounded inference intent metadata, owned and serialized by the same ComputerSavedData as ComputerStore. */
public final class ComputerJobStore {
    public record Reference(int position, String type, long revision) {
        public Reference {
            if (position<0 || position>8 || revision<1) throw new IllegalArgumentException("job reference");
            id(type);
        }
    }
    public record Job(UUID task, UUID computer, UUID host, UUID endpoint, UUID owner, UUID operation,
            String recipe, String signature, List<Reference> references, String state) {
        public Job {
            Objects.requireNonNull(task); Objects.requireNonNull(computer); Objects.requireNonNull(host); Objects.requireNonNull(endpoint);
            Objects.requireNonNull(owner); Objects.requireNonNull(operation); id(recipe); references=List.copyOf(references);
            if (!signature.matches("[0-9a-f]{64}") || references.isEmpty() || references.size()>9
                    || references.stream().map(Reference::position).distinct().count()!=references.size()
                    || !Set.of("ACTIVE","COMPLETED","CANCELLED").contains(state)) throw new IllegalArgumentException("job schema");
        }
        public Job state(String next) { return new Job(task,computer,host,endpoint,owner,operation,recipe,signature,references,next); }
    }
    private static void id(String s) { if (s==null || s.length()>240 || !s.matches("[a-z0-9_.-]+:[a-z0-9/._-]+")) throw new IllegalArgumentException("job id"); }
    private final Map<UUID,Job> jobs=new LinkedHashMap<>();
    private final Runnable dirty;
    public ComputerJobStore(Runnable dirty) { this.dirty=dirty; }
    public Optional<Job> get(UUID task) { return Optional.ofNullable(jobs.get(task)); }
    public Optional<Job> operation(UUID domain, UUID op) { return jobs.values().stream().filter(j->j.computer().equals(domain)&&j.operation().equals(op)).findFirst(); }
    public List<Job> snapshot() { return List.copyOf(jobs.values()); }
    public boolean room(UUID computer) {
        return (jobs.size()<ComputerStore.MAX_TOTAL_TASKS || jobs.values().stream().anyMatch(j->!j.state().equals("ACTIVE")))
                && (jobs.values().stream().filter(j->j.computer().equals(computer)).count()<ComputerStore.MAX_TASKS
                || jobs.values().stream().anyMatch(j->j.computer().equals(computer)&&!j.state().equals("ACTIVE")));
    }
    public void put(Job job) {
        if (!jobs.containsKey(job.task())) {
            if (!room(job.computer())) throw new IllegalStateException("inference job bound");
            while (jobs.size()>=ComputerStore.MAX_TOTAL_TASKS || jobs.values().stream().filter(j->j.computer().equals(job.computer())).count()>=ComputerStore.MAX_TASKS) {
                var old=jobs.values().stream().filter(j->!j.state().equals("ACTIVE") && (jobs.size()>=ComputerStore.MAX_TOTAL_TASKS || j.computer().equals(job.computer()))).findFirst().orElseThrow();
                jobs.remove(old.task());
            }
        }
        jobs.put(job.task(),job); dirty.run();
    }
    public static ComputerJobStore restore(List<Job> list, ComputerStore store, Runnable dirty) {
        var result=new ComputerJobStore(dirty);
        if (list==null) return result; // C1 schema-1 saves predate this optional field.
        if (list.size()>ComputerStore.MAX_TOTAL_TASKS) throw new IllegalArgumentException("job bound");
        var ops=new HashSet<String>(); var counts=new HashMap<UUID,Integer>();
        for (var j:list) {
            var d=store.domain(j.computer());
            if (d.isEmpty() || !d.get().owner().equals(j.owner()) || !ops.add(j.computer()+"/"+j.operation())
                    || result.jobs.put(j.task(),j)!=null || counts.merge(j.computer(),1,Integer::sum)>ComputerStore.MAX_TASKS)
                throw new IllegalArgumentException("job owner/duplicate/bound");
            if (j.state().equals("ACTIVE") && store.tasks().stream().noneMatch(t->t.id().equals(j.task())&&t.computer().equals(j.computer())
                    &&t.endpoint().equals(j.endpoint())&&t.operation().equals(j.operation()))) throw new IllegalArgumentException("orphan inference job");
        }
        return result;
    }
}
