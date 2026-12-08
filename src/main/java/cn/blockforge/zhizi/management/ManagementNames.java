package cn.blockforge.zhizi.management;

import java.nio.charset.StandardCharsets;

/** Shared pure name constraint; authorization and persistence stay at the world boundary. */
public final class ManagementNames {
    private ManagementNames(){}
    public static boolean valid(String name){
        if(name==null || name.isBlank() || name.length()>64)return false;
        for(int i=0;i<name.length();i++){char c=name.charAt(i);
            if(Character.isISOControl(c)||c==0x00a7)return false;
            if(Character.isHighSurrogate(c)){if(++i>=name.length()||!Character.isLowSurrogate(name.charAt(i)))return false;}
            else if(Character.isLowSurrogate(c))return false;
        }
        return name.getBytes(StandardCharsets.UTF_8).length<=256;
    }
}
