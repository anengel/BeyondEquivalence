package com.zhuyuhang.beyondemc.station;

import java.util.*;
import net.minecraft.core.*;
import net.minecraft.nbt.*;
import net.minecraft.world.item.ItemStack;
import com.wintercogs.beyonddimensions.api.storage.key.IStackKey;

import net.minecraft.resources.ResourceLocation;

/** One medium at one machine face. Direction 1 draws from the machine, 2 supplies it. */
public final class PipeConfig {
    public static final int MAX=2_100_000_000;
    public static final int FOLLOW=3;
    public static final int[] DEFAULT={1024,16000,1000000,16000};
    public static final String[] MEDIA={"物品","流体","能量 FE","化学品"};
    public final int kind;
    public int mode, color, signal, priority, rate;
    public boolean cross;
    public final int[] filter=new int[2];
    public final Entry[][] rules;
    public static final class Entry {
        public Face.Rule sample;
        public String name="";
        public int keep,target,low;
        boolean filling;
        boolean matches(int kind,IStackKey<?> key){
            if(kind==2)return true;
            if(kind==0)return sample!=null && sample.matches((ItemStack)key.getReadOnlyStack());
            return name.equals(ResourceChannel.ingredient(kind-1,key.getReadOnlyStack()));
        }
    }
    public PipeConfig(int kind){
        this.kind=kind;rate=DEFAULT[kind];
        rules=new Entry[2][kind==0?27:kind==2?1:9];
    }
    static final Entry ANY=new Entry();
    Entry match(int side,IStackKey<?> key){
        for(var e:rules[side])if(e!=null && e.matches(kind,key))return filter[side]==2?null:e;
        return filter[side]==1?null:ANY;
    }
    public boolean follows(){return filter[0]==FOLLOW;}
    public CompoundTag save(HolderLookup.Provider a){
        var t=new CompoundTag();
        t.putInt("mode",mode);t.putInt("color",color);t.putInt("signal",signal);
        t.putInt("priority",priority);t.putInt("rate",rate);t.putBoolean("cross",cross);
        var rows=new ListTag();
        for(int i=0;i<2;i++){
            t.putInt("filter"+i,filter[i]);
            for(int j=0;j<rules[i].length;j++){
                var e=rules[i][j];if(e==null)continue;
                var r=new CompoundTag();
                r.putInt("slot",i*27+j);r.putString("name",e.name);
                if(e.sample!=null)r.put("sample",e.sample.save(a));
                r.putInt("keep",e.keep);r.putInt("target",e.target);r.putInt("low",e.low);
                rows.add(r);
            }
        }
        t.put("rules",rows);
        return t;
    }
    static int value(CompoundTag t,String key,int max){
        int n=t.getInt(key);
        if(n<0 || n>max)throw new IllegalArgumentException("超出范围 "+key);
        return n;
    }
    public static PipeConfig read(int kind,CompoundTag t,HolderLookup.Provider a){
        var c=new PipeConfig(kind);
        c.mode=value(t,"mode",kind==2?2:3);c.color=value(t,"color",16);
        c.signal=value(t,"signal",3);c.priority=value(t,"priority",99);
        c.rate=value(t,"rate",MAX);c.cross=t.getBoolean("cross");
        if(c.rate==0)throw new IllegalArgumentException("每刻速率至少为 1");
        for(int i=0;i<2;i++)c.filter[i]=kind==2?0:value(t,"filter"+i,i==0 && kind==0?FOLLOW:2);
        for(var row:t.getList("rules",10)){
            var r=(CompoundTag)row;
            int n=value(r,"slot",53),i=n/27,j=n%27;
            if(j>=c.rules[i].length)throw new IllegalArgumentException("无效槽位");
            var e=new Entry();
            e.keep=value(r,"keep",MAX);e.target=value(r,"target",MAX);e.low=value(r,"low",e.target);
            if(kind==0)e.sample=Face.Rule.read(r.getCompound("sample"),a,false);
            if(kind==1 || kind==3){
                e.name=r.getString("name");
                if(e.name.length()>200 || ResourceLocation.tryParse(e.name)==null)throw new IllegalArgumentException("无效资源 ID");
            }
            c.rules[i][j]=e;
        }
        return c;
    }
}
