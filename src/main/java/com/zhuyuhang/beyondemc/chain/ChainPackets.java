package com.zhuyuhang.beyondemc.chain;

import com.wintercogs.beyonddimensions.api.dimensionnet.DimensionsNet;
import com.wintercogs.beyonddimensions.api.storage.key.KeyAmount;
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey;
import com.zhuyuhang.beyondemc.chain.ChainData.*;
import com.zhuyuhang.beyondemc.core.MintingGuard;
import com.zhuyuhang.beyondemc.emc.*;
import com.zhuyuhang.beyondemc.exchange.*;
import com.zhuyuhang.beyondemc.knowledge.NetKnowledgeStore;
import com.zhuyuhang.beyondemc.materialize.ItemMaterializer;
import com.zhuyuhang.beyondemc.network.NetworkData;
import moze_intel.projecte.api.ItemInfo;
import moze_intel.projecte.api.proxy.IEMCProxy;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.*;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.*;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import java.util.*;

/** Each action refers only to the previous server page. No stack, price, balance or network is accepted from C2S. */
public final class ChainPackets {
    public static final int OPEN=0, VIEW=1, PUT=2, TAKE=3, RETURN=4, SHOW=5, HIDE=6, REFILL=7, CLOSE=8;
    public static final int PAGE=18;
    public record Request(int action,CompoundTag data) implements CustomPacketPayload {
        static final Type<Request> TYPE=new Type<>(ResourceLocation.parse("beyondemc:chain_request"));
        static final StreamCodec<RegistryFriendlyByteBuf,Request> CODEC=StreamCodec.composite(
                ByteBufCodecs.VAR_INT,Request::action,ByteBufCodecs.COMPOUND_TAG,Request::data,Request::new);
        public Type<Request> type(){return TYPE;}
    }
    public record Reply(CompoundTag data) implements CustomPacketPayload {
        static final Type<Reply> TYPE=new Type<>(ResourceLocation.parse("beyondemc:chain_view"));
        static final StreamCodec<RegistryFriendlyByteBuf,Reply> CODEC=StreamCodec.composite(ByteBufCodecs.COMPOUND_TAG,Reply::data,Reply::new);
        public Type<Reply> type(){return TYPE;}
    }
    public static void register(PayloadRegistrar r){
        r.playToServer(Request.TYPE,Request.CODEC,(q,c)->c.enqueueWork(()->{
            if(c.player() instanceof ServerPlayer p && !p.isSpectator() && p.isAlive())handle(p,q);
        }));
        r.playToClient(Reply.TYPE,Reply.CODEC,(q,c)->c.enqueueWork(()->com.zhuyuhang.beyondemc.client.ChainScreen.accept(q.data)));
    }
    record Choice(ItemStack stack,int index,long price,ItemInfo info,long count){}
    private static final Map<ServerPlayer,ChainPackets> sessions=new IdentityHashMap<>();
    static void close(ServerPlayer p){sessions.remove(p);}
    static void reset(){sessions.clear();}
    private final Loadout set;
    private final int hand;
    private final List<Choice> options=new ArrayList<>();
    private final List<Entry> shown=new ArrayList<>();
    private String slot="",query="";
    private final Set<Integer> names=new HashSet<>();
    private int source,ePage,sPage,revision,netId=-1;
    private ChainPackets(Loadout set,int hand){this.set=set;this.hand=hand;}
    private static ItemStack stack(ServerPlayer p,int hand){
        return hand==1?p.getMainHandItem():hand==2?p.getOffhandItem():ChainRuntime.worn(p);
    }
    static void open(ServerPlayer p,int hand){
        var set=ChainData.of(p).resolve(stack(p,hand));
        if(set==null || ChainRuntime.occupied(set,p)){
            p.displayClientMessage(Component.literal("请佩戴维度饰链，或检查饰链存档与占用状态"),true);return;
        }
        var session=new ChainPackets(set,hand);
        sessions.put(p,session);
        session.send(p,"",true);
    }
    static void handle(ServerPlayer p,Request q){
        if(q.action==OPEN){open(p,0);return;}
        var s=sessions.get(p);
        if(s==null)return;
        var item=stack(p,s.hand);
        if(q.action==CLOSE || !item.is(ChainItem.ITEM.get()) || !s.set.id.equals(ChainData.id(item))
                || ChainRuntime.occupied(s.set,p)){close(p);return;}
        var tag=q.data;
        if(!tag.hasUUID("id") || !s.set.id.equals(tag.getUUID("id")))return;
        String error="";
        try{
            if(q.action==VIEW){
                String slot=tag.getString("slot");
                String query=tag.getString("query");
                if(slot.length()>160 || query.length()>64)return;
                s.slot=slot;
                s.source=Math.clamp(tag.getInt("source"),0,2);
                s.ePage=Math.max(0,tag.getInt("equipped"));
                s.sPage=Math.max(0,tag.getInt("page"));
                s.query=query.strip().toLowerCase(Locale.ROOT);
                s.names.clear();
                int[] ids=tag.getIntArray("names");
                if(ids.length<=12000)for(int id:ids)s.names.add(id);
            }else{
                if(tag.getInt("rev")!=s.revision)throw new IllegalArgumentException("列表已更新，请重新选择");
                s.change(p,q.action,tag.getInt("index"));
                ChainData.of(p).setDirty();
            }
        }catch(IllegalArgumentException rejected){error=rejected.getMessage();}
        s.send(p,error,false);
    }
    private ChainRuntime runtime(ServerPlayer p){
        var a=ChainRuntime.ACTIVE.get(p);
        return a!=null && a.set==set?a:null;
    }
    private void change(ServerPlayer p,int action,int index){
        var a=runtime(p);
        if(a!=null && !a.pending.isEmpty())throw new IllegalArgumentException("正在换装，请稍候");
        if(hand==0 && a==null)throw new IllegalArgumentException("请等待饰链生效");
        if(action==REFILL){
            set.refill=(set.refill+1)%3;set.retry=0;set.warned=false;set.status="";
            return;
        }
        var n=ChainRuntime.net(p);
        if((action==RETURN || action==PUT && source>0) && (n==null || n.getId()!=netId))
            throw new IllegalArgumentException("网络已更换或没有权限");
        if(action==HIDE && !slot.isEmpty() && !slot.equals(ChainData.TOTEM)){
            if(!set.hidden.add(slot)){set.hidden.remove(slot);set.display.remove(slot);}
        }else if(action==PUT){
            if(index<0 || index>=options.size())throw new IllegalArgumentException("请刷新物品列表");
            put(p,a,n,options.get(index));
        }else{
            if(index<0 || index>=shown.size())return;
            var e=shown.get(index);
            if(a!=null)a.capture();
            if(!set.entries.contains(e) || e.item.isEmpty())throw new IllegalArgumentException("物品不可用");
            if(action==SHOW){
                set.display.put(slot,e);set.hidden.remove(slot);
            }else if(action==TAKE || action==RETURN){
                if(a!=null && a.live.containsKey(e) && !a.slots.get(slot).removable(a.live.get(e)))
                    throw new IllegalArgumentException("该饰品禁止卸下");
                var inv=p.getInventory();
                int pos=inv.getSlotWithRemainingSpace(e.item);
                if(pos<0 || inv.getItem(pos).getCount()+e.item.getCount()>e.item.getMaxStackSize())pos=inv.getFreeSlot();
                if(action==TAKE && pos<0)throw new IllegalArgumentException("背包已满");
                if(action==RETURN && !deposit(n,e.item,true))throw new IllegalArgumentException("网络没有空间");
                Integer old=a==null?null:a.live.get(e);
                if(a!=null)a.release(e);
                // Native unequip hooks run before the item leaves the necklace. If storage
                // changed during the callback, restore the same slot and keep the entry.
                if(action==RETURN){
                    if(!deposit(n,e.item,false)){
                        if(old!=null)a.attach(e,old);
                        throw new IllegalArgumentException("网络没有空间");
                    }
                }else{
                    if(inv.getItem(pos).isEmpty())inv.setItem(pos,e.item.copy());
                    else if(ItemStack.isSameItemSameComponents(inv.getItem(pos),e.item)
                            && inv.getItem(pos).getCount()+e.item.getCount()<=e.item.getMaxStackSize())
                        inv.getItem(pos).grow(e.item.getCount());
                    else {
                        if(old!=null)a.attach(e,old);
                        throw new IllegalArgumentException("背包已变化");
                    }
                    inv.setChanged();
                }
                set.remove(e);
                if(slot.equals(ChainData.TOTEM))set.refill=2;
            }
        }
        if(a!=null && !slot.equals(ChainData.TOTEM))a.render(slot);
    }
    private boolean deposit(DimensionsNet n,ItemStack stack,boolean simulate){
        MintingGuard.enter();
        try{
            boolean ok=n.getUnifiedStorage().insert(new ItemStackKey(stack),stack.getCount(),simulate).amount()==0;
            if(ok && !simulate)ItemMaterializer.scheduleRefresh(n);
            return ok;
        }finally{MintingGuard.exit();}
    }
    private void put(ServerPlayer p,ChainRuntime a,DimensionsNet n,Choice c){
        ItemStack s=c.stack.copyWithCount(1);
        if(s.isEmpty() || s.is(ChainItem.ITEM.get()))throw new IllegalArgumentException("禁止嵌套");
        int position=-1;
        if(slot.equals(ChainData.TOTEM)){
            if(set.totem()!=null || !s.is(Items.TOTEM_OF_UNDYING))throw new IllegalArgumentException("图腾位已满");
        }else if(a!=null){
            position=a.prepare(slot,s);
        }else{
            var h=ChainSlots.all(p).get(slot);
            if(h==null || !h.accepts(s) || !h.valid(0,s))throw new IllegalArgumentException("当前无法佩戴此饰品");
        }
        if(source==0){
            var from=p.getInventory().getItem(c.index);
            if(!ItemStack.isSameItemSameComponents(from,s))throw new IllegalArgumentException("背包物品已更换");
            p.getInventory().removeItem(c.index,1);
        }else if(source==1){
            var storage=n.getUnifiedStorage();
            var key=new ItemStackKey(s);
            if(storage.getStackByKey(key).amount()<1 || storage.extract(key,1,false,false).amount()!=1)
                throw new IllegalArgumentException("网络实物不足");
        }else{
            if(!NetKnowledgeStore.knows(n,c.info) || EmcDepositHandler.skipReason(s)!=null)
                throw new IllegalArgumentException("网络未学习或不允许兑换");
            var check=ExchangeService.validate(n,c.info,1);
            if(!check.ok())throw new IllegalArgumentException(check.reason());
            if(c.price!=check.unitPrice())throw new IllegalArgumentException("价格变动，请重新确认");
            long paid=NetEmcAccessor.spendEmc(n,c.price);
            if(paid!=c.price){NetEmcAccessor.addEmc(n,paid);throw new IllegalArgumentException("余额不足");}
            NetworkData.of(n).record(n,"饰链兑换",NetworkData.id(c.info),-paid);
            ItemMaterializer.scheduleRefresh(n);
        }
        Entry e=new Entry(slot,s);
        set.entries.add(e);
        if(position>=0)a.attach(e,position);
    }
    private boolean matches(ItemStack s){
        if(query.isEmpty())return true;
        var id=BuiltInRegistries.ITEM.getKey(s.getItem());
        if(query.startsWith("@"))return id.getNamespace().contains(query.substring(1));
        return names.contains(BuiltInRegistries.ITEM.getId(s.getItem())) || id.toString().contains(query)
                || s.getHoverName().getString().toLowerCase(Locale.ROOT).contains(query);
    }
    // Page payloads stay bounded even for container items with large component data.
    // The exact original is retained server-side and is the only object used in transfers.
    private static Tag preview(ServerPlayer p,ItemStack item){
        var tag=item.save(p.registryAccess());
        if(tag.sizeInBytes()<=24000)return tag;
        var icon=item.getItem().getDefaultInstance();
        icon.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,
                Component.literal(item.getHoverName().getString()+"（仅预览基础外观）"));
        return icon.save(p.registryAccess());
    }
    private void choices(ServerPlayer p,DimensionsNet n,ChainSlots h,CompoundTag reply){
        boolean totem=slot.equals(ChainData.TOTEM);
        if(!totem && h==null || source!=0 && n==null || totem && set.totem()!=null)return;
        List<Choice> found=new ArrayList<>();
        Collection<?> rows=source==0?p.getInventory().items:source==1?n.getUnifiedStorage().getStorage():NetKnowledgeStore.get(n);
        int index=-1;
        for(Object row:rows){
            index++;
            ItemStack item;
            ItemInfo info=null;
            long count=1,price=0;
            if(row instanceof KeyAmount k && k.key() instanceof ItemStackKey key && k.amount()>0){
                item=key.getReadOnlyStack();count=k.amount();
            }else if(row instanceof ItemInfo known){info=known;item=known.createStack();}
            else if(row instanceof ItemStack stack){item=stack;count=item.getCount();}
            else continue;
            if(item.isEmpty() || item.is(ChainItem.ITEM.get()) || !matches(item))continue;
            if(totem?!item.is(Items.TOTEM_OF_UNDYING):!h.accepts(item))continue;
            if(info!=null){
                if(EmcDepositHandler.skipReason(item)!=null || (price=IEMCProxy.INSTANCE.getValue(info))<=0)continue;
            }
            found.add(new Choice(item.copyWithCount(1),index,price,info,count));
        }
        sPage=Math.min(sPage,Math.max(0,(found.size()-1)/PAGE));
        reply.putInt("available",found.size());
        var list=new ListTag();
        for(var c:found.subList(sPage*PAGE,Math.min(found.size(),(sPage+1)*PAGE))){
            var row=new CompoundTag();
            row.put("item",preview(p,c.stack));row.putLong("price",c.price);row.putLong("count",c.count);
            list.add(row);options.add(c);
        }
        reply.put("options",list);
    }
    private void send(ServerPlayer p,String error,boolean open){
        var a=runtime(p);
        var n=ChainRuntime.net(p);
        var slots=a==null?ChainSlots.all(p):a.slots;
        var tag=new CompoundTag();
        tag.putBoolean("open",open);
        tag.putUUID("id",set.id);
        tag.putBoolean("active",a!=null);
        tag.putInt("rev",++revision);
        tag.putInt("pending",a==null?0:a.pending.size());
        netId=n==null?-1:n.getId();
        tag.putInt("net",netId);
        tag.putLong("balance",n==null?0:NetEmcAccessor.getEmc(n));
        tag.putString("error",error);
        tag.putString("slot",slot);
        tag.putString("status",set.totem()!=null?"已就绪":set.refill==2?"已暂停":a==null?"佩戴后补货":set.status.isEmpty()?"等待补货":set.status);
        tag.putInt("mode",set.refill);
        options.clear();shown.clear();
        if(slot.isEmpty()){
            var types=new LinkedHashSet<String>();
            types.add(ChainData.TOTEM);
            slots.keySet().stream().filter(k->k.startsWith("c/")).forEach(types::add);
            types.addAll(slots.keySet());
            set.entries.forEach(e->types.add(e.slot));
            var list=new ListTag();
            for(String type:types){
                var row=new CompoundTag();
                row.putString("id",type);
                int total=0,active=0;
                for(Entry e:set.entries)if(e.slot.equals(type)){
                    total++;
                    if(a!=null && (a.live.containsKey(e) || type.equals(ChainData.TOTEM)))active++;
                    if(!row.contains("icon") && !e.item.isEmpty())row.putString("icon",BuiltInRegistries.ITEM.getKey(e.item.getItem()).toString());
                }
                row.putInt("total",total);row.putInt("active",active);list.add(row);
            }
            tag.put("types",list);
        }else{
            var all=set.entries.stream().filter(e->e.slot.equals(slot)).toList();
            var items=all.stream().filter(e->query.isEmpty() || !e.item.isEmpty() && matches(e.item)).toList();
            Entry selected=set.display.get(slot);
            if(selected==null || a!=null && !a.live.containsKey(selected))
                selected=all.stream().filter(e->a==null || a.live.containsKey(e)).findFirst().orElse(null);
            ePage=Math.min(ePage,Math.max(0,(items.size()-1)/PAGE));
            var list=new ListTag();
            for(Entry e:items.subList(ePage*PAGE,Math.min(items.size(),(ePage+1)*PAGE))){
                var row=new CompoundTag();
                row.put("item",preview(p,e.item.isEmpty()?Items.BARRIER.getDefaultInstance():e.item));
                row.putString("reason",e.unresolved!=null?"物品模组缺失，已保留数据":a==null?"佩戴饰链后生效":e.reason);
                row.putBoolean("display",!set.hidden.contains(slot) && selected==e);
                list.add(row);shown.add(e);
            }
            tag.putBoolean("hidden",set.hidden.contains(slot));
            tag.put("items",list);tag.putInt("total",items.size());
            tag.putInt("equipped",ePage);
            tag.putInt("source",source);
            choices(p,n,slots.get(slot),tag);
            tag.putInt("page",sPage);
        }
        PacketDistributor.sendToPlayer(p,new Reply(tag));
    }
}
