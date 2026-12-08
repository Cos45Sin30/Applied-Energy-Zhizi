package cn.blockforge.zhizi.network;

import cn.blockforge.zhizi.management.ManagementSnapshot;
import java.util.Objects;
import java.util.function.*;

/** Common-safe single snapshot inbox. C7 installs callbacks from its CLIENT-only registration.
 * Handler storage has no Minecraft/client/screen class reference and retains only the current page. */
public final class ManagementClientInbox {
    private ManagementClientInbox(){}
    private static Predicate<ManagementSnapshot> current=s->false;
    private static Consumer<ManagementSnapshot> receiver=s->{};
    private static ManagementSnapshot latest;
    public static synchronized void install(Predicate<ManagementSnapshot> currentMenu,Consumer<ManagementSnapshot> callback){
        current=Objects.requireNonNull(currentMenu);receiver=Objects.requireNonNull(callback);latest=null;
    }
    public static synchronized void clear(){latest=null;}
    public static synchronized ManagementSnapshot latest(){return latest;}
    public static synchronized void accept(ManagementSnapshot snapshot){
        if(!current.test(snapshot))return;
        if(latest!=null && latest.sessionId().equals(snapshot.sessionId()) && latest.containerId()==snapshot.containerId()
            && latest.requestId()>snapshot.requestId())return;
        latest=snapshot;receiver.accept(snapshot);
    }
}
