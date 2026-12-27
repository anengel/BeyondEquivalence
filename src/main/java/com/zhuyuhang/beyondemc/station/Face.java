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
    // 0 manual, 1 linked pipe demand (physical), 2 demand with EMC fallback.
    public int follow;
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
    // SIZE is the width of a page, including the original on-disk page zero.
    public Rule[] out=new Rule[SIZE], in=new Rule[SIZE];
    private record Template(ItemStack stack) {
        @Override public int hashCode(){return ItemStack.hashItemAndComponents(stack);}
        @Override public boolean equals(Object o){
            return o instanceof Template t && ItemStack.isSameItemSameComponents(stack,t.stack);
        }
    }
    private Map<Template,Rule> senders;
    private Map<Template,Rule> exactInputs;
    private Map<Item,Rule> idInputs;
    private List<Rule> tagRules;
    boolean prioritized, broad;
    int[] sendSlots, receiveSlots, highSlots, normalSlots;
    private static int[] occupied(Rule[] rules){
        return java.util.stream.IntStream.range(0,rules.length).filter(i->rules[i]!=null).toArray();
    }
    void index(){
        sendSlots=occupied(out);receiveSlots=occupied(in);
        highSlots=Arrays.stream(sendSlots).filter(i->out[i].priority).toArray();
        normalSlots=Arrays.stream(sendSlots).filter(i->!out[i].priority).toArray();
        senders=new HashMap<>();
        for(int i:sendSlots)if(senders.put(new Template(out[i].item),out[i])!=null)
            throw new IllegalArgumentException("同一面不可重复送料");
        prioritized=broad=false;
        exactInputs=new HashMap<>();idInputs=new IdentityHashMap<>();tagRules=new ArrayList<>();
        for(int i:receiveSlots){
            var r=in[i];
            prioritized|=r.priority;broad|=r.match!=0;
            if(r.match==2)tagRules.add(r);
            else if(r.match==1)idInputs.putIfAbsent(r.item.getItem(),r);
            else exactInputs.putIfAbsent(new Template(r.item),r);
            r.order=i;
        }
    }

    public static final class Rule {
        public final ItemStack item;
        public boolean buy=true, physical, priority;
        public int keep, target, low, match;
        private int order;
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
        if(senders!=null && out.length>SIZE)return senders.get(new Template(s));
        for(var r:out)if(r!=null && r.matches(s))return r;
        return null;
    }
    // All/blacklist can take per-item overrides in all mode. Outputs always win.
    static final Rule ANY=new Rule(ItemStack.EMPTY);
    public Rule receiver(ItemStack s){
        if(s.isEmpty() || (direction&RECEIVE)==0 || ((direction&SEND)!=0 && sender(s)!=null))return null;
        Rule found=null;
        if(exactInputs==null || in.length==SIZE){
            for(var r:in)if(r!=null && r.matches(s)){found=r;break;}
        }else{
            // Preserve the earliest matching rule across components, IDs and tags.
            found=exactInputs.get(new Template(s));
            var byId=idInputs.get(s.getItem());
            if(byId!=null && (found==null || byId.order<found.order))found=byId;
            for(var r:tagRules){
                if(found!=null && found.order<r.order)break;
                if(r.matches(s)){found=r;break;}
            }
        }
        if(found!=null)return filter==2?null:found;
        return filter==0?null:ANY;
    }
    public int pages(){return Math.max(in.length,out.length)/SIZE;}
    public CompoundTag page(HolderLookup.Provider access,int page){
        var t=new CompoundTag();
        t.putInt("follow",follow);
        t.putInt("dir",direction);t.putInt("link",connection);t.putInt("signal",redstone);t.putInt("input",signalInput);
        t.putInt("filter",filter);t.putInt("rate",rate);t.putInt("batch",batch);
        for(var c:channels)t.put("resource"+c.kind,c.save());
        t.put("rules",rows(access,page));
        return t;
    }
    private ListTag rows(HolderLookup.Provider access,int page){
        var entries=new ListTag();
        for(int i=0;i<2*SIZE;i++){
            var list=i<SIZE?out:in;
            int slot=page*SIZE+i%SIZE;
            if(slot>=list.length)continue;
            var r=list[slot];
            if(r==null)continue;
            var row=r.save(access);row.putInt("slot",i);entries.add(row);
        }
        return entries;
    }
    public CompoundTag save(HolderLookup.Provider access){
        var t=page(access,0);
        if(pages()>1){
            var extra=new ListTag();
            for(int p=1;p<pages();p++)extra.add(rows(access,p));
            t.put("pages",extra);
        }
        return t;
    }
    private static Rule[] replace(Rule[] before,Rule[] edited,int page){
        int start=page*SIZE;
        if(start>=before.length && Arrays.stream(edited).allMatch(Objects::isNull))return before;
        var result=Arrays.copyOf(before,Math.max(before.length,start+SIZE));
        System.arraycopy(edited,0,result,start,SIZE);
        return trim(result);
    }
    private static Rule[] trim(Rule[] rules){
        int n=rules.length;
        while(n>SIZE && rules[n-1]==null)n--;
        int length=((n-1)/SIZE+1)*SIZE;
        return rules.length==length?rules:Arrays.copyOf(rules,length);
    }
    // Only a single page is editable per request. Build and validate before publishing.
    Face edit(CompoundTag tag,HolderLookup.Provider access,int page){
        if(page<0 || page>pages() || tag.contains("pages"))throw new IllegalArgumentException("无效的名单页");
        var next=read(tag,access);
        next.out=replace(out,next.out,page);
        next.in=replace(in,next.in,page);
        next.index();
        return next;
    }
    public static Face read(CompoundTag t,HolderLookup.Provider access){
        var f=new Face();
        f.follow=value(t,"follow",2);
        f.direction=value(t,"dir",3);f.connection=Math.max(1,value(t,"link",3));
        f.redstone=value(t,"signal",3);f.signalInput=value(t,"input",6);f.filter=value(t,"filter",2);
        f.rate=value(t,"rate",65536);f.batch=Math.max(1,value(t,"batch",65536));
        for(int i=0;i<f.channels.length;i++)if(t.contains("resource"+i))
            f.channels[i]=ResourceChannel.read(i,t.getCompound("resource"+i));
        f.refresh();
        var extra=t.getList("pages",Tag.TAG_LIST);
        if(!extra.isEmpty()){
            f.out=new Rule[(extra.size()+1)*SIZE];
            f.in=new Rule[f.out.length];
        }
        f.readRows(t.getList("rules",10),0,access);
        for(int p=0;p<extra.size();p++)f.readRows(extra.getList(p),p+1,access);
        f.out=trim(f.out);f.in=trim(f.in);
        f.index();
        return f;
    }
    private void readRows(ListTag entries,int page,HolderLookup.Provider access){
        for(Tag entry:entries){
            var row=(CompoundTag)entry;
            int i=value(row,"slot",SIZE*2-1);
            var rule=Rule.read(row,access,i<SIZE);
            var rules=i<SIZE?out:in;
            int slot=page*SIZE+i%SIZE;
            if(rules[slot]!=null)throw new IllegalArgumentException("重复的名单槽位");
            rules[slot]=rule;
        }
    }
}
