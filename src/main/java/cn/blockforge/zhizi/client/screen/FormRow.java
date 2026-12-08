package cn.blockforge.zhizi.client.screen;

import java.util.function.*;
import net.minecraft.network.chat.Component;

/** A form row retains its backing draft text; scrolling never relies on widget-local storage. */
public record FormRow(Component label,Supplier<String> value,Consumer<String> setter,Runnable action,int maxLength,boolean enabled) {
    public static FormRow note(Component label){return new FormRow(label,null,null,null,0,true);}
    public static FormRow input(Component label,Supplier<String> value,Consumer<String> setter,int max,boolean enabled){return new FormRow(label,value,setter,null,max,enabled);}
    public static FormRow button(Component label,Runnable action,boolean enabled){return new FormRow(label,null,null,action,0,enabled);}
}
