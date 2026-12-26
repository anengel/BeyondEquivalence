package com.zhuyuhang.beyondemc.mixin;

import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.*;
import java.util.*;

public final class ChainPlugin implements IMixinConfigPlugin {
    public boolean shouldApplyMixin(String target, String mixin) {
        ClassLoader loader=getClass().getClassLoader();
        return loader.getResource("top/theillusivec4/curios/api/CuriosApi.class")!=null
                && loader.getResource(target.replace('.','/')+".class")!=null;
    }
    public void onLoad(String name) {}
    public String getRefMapperConfig() { return null; }
    public void acceptTargets(Set<String> own,Set<String> other) {}
    public List<String> getMixins() { return null; }
    public void preApply(String name,ClassNode node,String mixin,IMixinInfo info) {}
    public void postApply(String name,ClassNode node,String mixin,IMixinInfo info) {}
}
