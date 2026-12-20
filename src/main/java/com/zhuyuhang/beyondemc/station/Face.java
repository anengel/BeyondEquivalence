package com.zhuyuhang.beyondemc.station;

import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.*;
import java.util.*;

/** Per-face templates, never inventories. Directions are relative to the network. */
public final class Face {
    public static final int SEND=1, RECEIVE=2, ACTIVE=1, PIPE=2, SIZE=27;
    public int direction, connection=3, redstone, signalInput, filter, rate, batch=64;
    public final ResourceChannel[] channels={
            new ResourceChannel(ResourceChannel.FLUID),new ResourceChannel(ResourceChannel.ENERGY),
            new ResourceChannel(ResourceChannel.CHEMICAL)};
    boolean resources;
    void refresh(){
        resources=false;
        for(var c:channels){
            c.reset();
            if(c.direction!=0)resources=true;
        }
    }
    public int arrows(){
        int value=direction;
        for(var c:channels)value|=c.direction;
        return value;
    }
    public final Rule[] out=new Rule[SIZE], in=new Rule[SIZE];

    public static final class Rule {
        public final ItemStack item;
        public boolean buy=true, physical, priority;
        public int keep, target, low, match;
        public String tag="";
        public Rule(ItemStack stack){item=stack.copyWithCount(1);}
        public boolean matches(ItemStack s){
            if(s.isEmpty())return false;
            if(match==1)return item.is(s.getItem());
            if(match==2){
                var id=ResourceLocation.tryParse(tag);
                return id!=null && s.is(TagKey.create(Registries.ITEM,id));
            }
            return ItemStack.isSameItemSameComponents(item,s);
        }
        CompoundTag save(HolderLookup.Provider access){
            var t=new CompoundTag();
            t.put("item",item.save(access));
            t.putBoolean("buy",buy);t.putBoolean("physical",physical);t.putBoolean("priority",priority);
            t.putInt("keep",keep);t.putInt("target",target);t.putInt("low",low);
            t.putInt("match",match);t.putString("tag",tag);
            return t;
        }
        static Rule read(CompoundTag t,HolderLookup.Provider access,boolean output){
            ItemStack sample=ItemStack.parseOptional(access,t.getCompound("item"));
            if(sample.isEmpty())throw new IllegalArgumentException("无效的样品");
            var r=new Rule(sample);
            r.buy=t.getBoolean("buy");r.physical=t.getBoolean("physical");r.priority=t.getBoolean("priority");
            r.keep=value(t,"keep",Integer.MAX_VALUE);
            if(output){
                r.target=value(t,"target",Integer.MAX_VALUE);
                r.low=r.target==0?0:value(t,"low",r.target);
            }else{
                r.match=value(t,"match",2);
                if(r.match==2){
                    r.tag=t.getString("tag");
                    if(ResourceLocation.tryParse(r.tag)==null)throw new IllegalArgumentException("请输入有效的标签");
                }
            }
            return r;
        }
    }

    private static int value(CompoundTag t,String key,int max){
        int v=t.getInt(key);
        if(v<0 || v>max)throw new IllegalArgumentException("请检查数量和触发线");
        return v;
    }
    public Rule sender(ItemStack s){
        for(var r:out)if(r!=null && r.matches(s))return r;
        return null;
    }
    // All/blacklist can take per-item overrides in all mode. Outputs always win.
    static final Rule ANY=new Rule(ItemStack.EMPTY);
    public Rule receiver(ItemStack s){
        if(s.isEmpty() || (direction&RECEIVE)==0 || ((direction&SEND)!=0 && sender(s)!=null))return null;
        for(var r:in)if(r!=null && r.matches(s))return filter==2?null:r;
        return filter==0?null:ANY;
    }
    public CompoundTag save(HolderLookup.Provider access){
        var t=new CompoundTag();
        t.putInt("dir",direction);t.putInt("link",connection);t.putInt("signal",redstone);t.putInt("input",signalInput);
        t.putInt("filter",filter);t.putInt("rate",rate);t.putInt("batch",batch);
        for(var c:channels)t.put("resource"+c.kind,c.save());
        var entries=new ListTag();
        for(int i=0;i<2*SIZE;i++){
            var r=i<SIZE?out[i]:in[i-SIZE];
            if(r==null)continue;
            var row=r.save(access);row.putInt("slot",i);entries.add(row);
        }
        t.put("rules",entries);
        return t;
    }
    public static Face read(CompoundTag t,HolderLookup.Provider access){
        var f=new Face();
        f.direction=value(t,"dir",3);f.connection=Math.max(1,value(t,"link",3));
        f.redstone=value(t,"signal",3);f.signalInput=value(t,"input",6);f.filter=value(t,"filter",2);
        f.rate=value(t,"rate",65536);f.batch=Math.max(1,value(t,"batch",65536));
        for(int i=0;i<f.channels.length;i++)if(t.contains("resource"+i))
            f.channels[i]=ResourceChannel.read(i,t.getCompound("resource"+i));
        f.refresh();
        for(Tag entry:t.getList("rules",10)){
            var row=(CompoundTag)entry;
            int i=value(row,"slot",SIZE*2-1);
            var rule=Rule.read(row,access,i<SIZE);
            if(i<SIZE && f.sender(rule.item)!=null)throw new IllegalArgumentException("同一面不可重复送料");
            (i<SIZE?f.out:f.in)[i%SIZE]=rule;
        }
        return f;
    }
}
