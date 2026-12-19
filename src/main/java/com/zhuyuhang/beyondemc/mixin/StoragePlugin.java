package com.zhuyuhang.beyondemc.mixin;

import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.*;
import java.util.*;

public final class StoragePlugin implements IMixinConfigPlugin {
    public boolean shouldApplyMixin(String target, String mixin) {
        String type=mixin.endsWith("AeCellMixin") ? "appeng.api.stacks.KeyCounter"
                : "com.refinedmods.refinedstorage.api.resource.ResourceAmount";
        try { Class.forName(type,false,getClass().getClassLoader()); return true; }
        catch (ClassNotFoundException | LinkageError absent) { return false; }
    }
    public void onLoad(String name) {}
    public String getRefMapperConfig() { return null; }
    public void acceptTargets(Set<String> own,Set<String> other) {}
    public List<String> getMixins() { return null; }
    public void preApply(String name,ClassNode node,String mixin,IMixinInfo info) {}
    public void postApply(String name,ClassNode node,String mixin,IMixinInfo info) {}
}
