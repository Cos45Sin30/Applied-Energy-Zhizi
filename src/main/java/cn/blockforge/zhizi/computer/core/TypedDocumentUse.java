package cn.blockforge.zhizi.computer.core;

import java.util.Collection;
import java.util.Set;
import java.util.UUID;

/** A typed document cannot change underneath a task which still holds its execution context/RU. */
public final class TypedDocumentUse {
    private TypedDocumentUse() {}
    private static final Set<String> ACTIVE=Set.of("STARTING","RUNNING","PAUSED");
    public static boolean busy(Collection<ComputerStore.Task> tasks,UUID computer,String type) {
        return tasks.stream().anyMatch(t->t.computer().equals(computer)&&t.type().equals(type)&&ACTIVE.contains(t.state()));
    }
}
