package com.zhuyuhang.beyondemc.chain;

import com.zhuyuhang.beyondemc.BeyondEmc;
import com.zhuyuhang.beyondemc.chain.ChainData.*;
import com.zhuyuhang.beyondemc.exchange.*;
import com.zhuyuhang.beyondemc.network.*;
import com.wintercogs.beyonddimensions.api.dimensionnet.DimensionsNet;
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey;
import net.minecraft.advancements.CriteriaTriggers;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.neoforged.bus.api.*;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.*;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import top.theillusivec4.curios.api.*;
import java.util.*;

public final class ChainRuntime {
    static final Map<ServerPlayer,ChainRuntime> ACTIVE=new IdentityHashMap<>();
    private static final Map<UUID,ServerPlayer> OWNERS=new HashMap<>();
    static final int BATCH=16;
    final ServerPlayer player;
    final Loadout set;
    final Map<String,ChainSlots> slots;
    final Map<Entry,Integer> live=new IdentityHashMap<>();
    final ArrayDeque<Entry> pending=new ArrayDeque<>();
    private final Set<String> extended=new HashSet<>();
    private final Map<String,Integer> next=new HashMap<>();
    private final Map<String,Integer> capacity=new HashMap<>();
    private final Map<String,TreeSet<Integer>> holes=new HashMap<>();

    private ChainRuntime(ServerPlayer p,Loadout loadout){
        player=p;set=loadout;slots=ChainSlots.all(p);
        set.retry=0;set.warned=false;set.status="";
        for(var e:set.entries){
            if(e.slot.equals(ChainData.TOTEM))continue;
            e.reason="正在换装";
            pending.addLast(e);
            capacity.merge(e.slot,1,Integer::sum);
        }
    }
    static ItemStack worn(Player p){
        var inv=CuriosApi.getCuriosInventory(p).orElse(null);
        if(inv==null)return ItemStack.EMPTY;
        var h=inv.getCurios().get("necklace");
        if(h==null)return ItemStack.EMPTY;
        int count=h.getSlots()-ChainSlots.extra(h.getModifiers());
        for(int i=0;i<count;i++){
            var stack=h.getStacks().getStackInSlot(i);
            if(stack.is(ChainItem.ITEM.get()) && h.getActiveStates().get(i))return stack;
        }
        return ItemStack.EMPTY;
    }
    public static boolean expanded(SlotContext ctx){
        if(ctx==null || !(ctx.entity() instanceof Player p))return false;
        var h=CuriosApi.getCuriosInventory(p).map(inv->inv.getCurios().get(ctx.identifier())).orElse(null);
        return h!=null && ChainSlots.extra(h.getModifiers())>0
                && ctx.index()>=h.getSlots()-ChainSlots.extra(h.getModifiers());
    }
    /** Another item can grant or revoke ordinary slots while the necklace is worn.
     * Empty the projection before the host resizes so its overflow code never drops our items. */
    public static void changing(net.minecraft.world.entity.LivingEntity entity,String type,int base){
        if(!(entity instanceof ServerPlayer p))return;
        var a=ACTIVE.get(p);
        if(a==null)return;
        var s=a.slots.get(type);
        if(s==null || base==s.base || base<0)return;
        s.base=base;
        if(!a.extended.contains(type))return;
        var rows=a.live.keySet().stream().filter(e->e.slot.equals(type)).toList();
        for(var e:rows){
            int i=a.live.remove(e);
            e.item=s.get(i);
            s.clear(i);
            if(e.item.isEmpty())a.set.remove(e);
            else {e.reason="重新适配栏位";a.pending.addLast(e);}
        }
        a.holes.remove(type);
        a.next.remove(type);
    }
    static boolean occupied(Loadout set,ServerPlayer p){
        return OWNERS.containsKey(set.id) && OWNERS.get(set.id)!=p;
    }
    static boolean removable(ServerPlayer p){
        var active=ACTIVE.get(p);
        if(active==null)return true;
        if(!active.pending.isEmpty())return false;
        for(var row:active.live.entrySet()){
            var s=active.slots.get(row.getKey().slot);
            if(!s.removable(row.getValue()))return false;
        }
        return true;
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void tick(PlayerTickEvent.Pre event){
        if(event.getEntity() instanceof ServerPlayer player)step(player);
    }
    static void step(ServerPlayer p){
        var a=ACTIVE.get(p);
        ItemStack worn=p.isAlive() && !p.isSpectator()?worn(p):ItemStack.EMPTY;
        if(a!=null && (worn.isEmpty() || !a.set.id.equals(ChainData.id(worn)))){
            detach(p);a=null;
        }
        if(worn.isEmpty())return;
        if(a==null){
            var set=ChainData.of(p).resolve(worn);
            if(set==null || occupied(set,p))return;
            a=new ChainRuntime(p,set);
            OWNERS.put(set.id,p);
            ACTIVE.put(p,a);
        }
        a.process();
        a.refill();
    }
    private void process(){
        if(pending.isEmpty())return;
        Set<String> changed=new HashSet<>();
        for(int i=0;i<BATCH && !pending.isEmpty();i++){
            Entry e=pending.removeFirst();
            try{
                int index=prepare(e.slot,e.item);
                attach(e,index);
                changed.add(e.slot);
            }catch(RuntimeException failure){
                e.reason=failure instanceof IllegalArgumentException ? failure.getMessage() : "饰品接口不兼容，可取回";
                if(!(failure instanceof IllegalArgumentException))BeyondEmc.LOGGER.warn("饰链激活失败 {}",e.slot,failure);
            }
        }
        changed.forEach(this::render);
    }
    int prepare(String slot,ItemStack item){
        var s=slots.get(slot);
        if(s==null || item.isEmpty())throw new IllegalArgumentException("缺少栏位或模组");
        if(item.is(ChainItem.ITEM.get()) || !s.accepts(item))throw new IllegalArgumentException("栏位不适用或禁止嵌套");
        int available=s.size();
        var free=holes.get(slot);
        int offset=free!=null && !free.isEmpty()?free.first():next.getOrDefault(slot,0);
        int index=s.base+offset;
        if(index>=available){
            extended.add(slot);
            s.resize(Math.max(capacity.getOrDefault(slot,0),offset+BATCH));
        }
        if(index>=s.size() || !s.get(index).isEmpty())throw new IllegalArgumentException("栏位无法扩展");
        if(!s.valid(index,item))throw new IllegalArgumentException("原模组拒绝佩戴，请检查唯一、互斥或穿戴条件");
        return index;
    }
    void attach(Entry e,int i){
        var s=slots.get(e.slot);
        s.set(i,e.item);
        live.put(e,i);
        if(holes.containsKey(e.slot))holes.get(e.slot).remove(i-s.base);
        e.reason="";
        int offset=i-s.base;
        next.merge(e.slot,offset+1,Math::max);
    }
    void release(Entry e){
        Integer i=live.get(e);
        if(i==null)return;
        var s=slots.get(e.slot);
        s.clear(i);
        holes.computeIfAbsent(e.slot,k->new TreeSet<>()).add(i-s.base);
        live.remove(e);
    }
    void render(String slot){
        var s=slots.get(slot);
        if(s==null)return;
        Entry chosen=set.display.get(slot);
        if(!live.containsKey(chosen)){
            chosen=null;
            for(Entry e:set.entries)if(e.slot.equals(slot) && live.containsKey(e)){chosen=e;break;}
        }
        int target=chosen==null || set.hidden.contains(slot)?-1:live.get(chosen);
        var flags=s.renders();
        boolean changed=false;
        for(int i=s.base;i<flags.size();i++){
            if(flags.get(i)!=(i==target)){flags.set(i,i==target);changed=true;}
        }
        if(changed)s.sync();
    }
    // Items may break or be replaced by their own mod during a tick. Never resurrect an empty slot.
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void after(PlayerTickEvent.Post event){
        if(event.getEntity() instanceof ServerPlayer p){
            var a=ACTIVE.get(p);
            if(a!=null)a.capture();
        }
    }
    void capture(){
        // Flush lazy resize callbacks before iterating the active map.
        for(String slot:extended)slots.get(slot).size();
        for(var it=live.entrySet().iterator();it.hasNext();){
            var row=it.next();
            Entry e=row.getKey();
            var s=slots.get(e.slot);
            int i=row.getValue();
            if(i>=s.size())continue; // an upstream handler was removed
            e.item=s.get(i);
            if(e.item.isEmpty()){
                it.remove();
                set.remove(e);
                holes.computeIfAbsent(e.slot,k->new TreeSet<>()).add(i-s.base);
                render(e.slot);
            }
        }
        // Mutable components can change in place without a stack change event.
        ChainData.of(player).setDirty();
    }
    static void detach(ServerPlayer p){
        var a=ACTIVE.get(p);
        if(a==null)return;
        a.capture();
        ACTIVE.remove(p);
        for(Entry e:List.copyOf(a.live.keySet()))a.release(e);
        for(String id:a.extended)a.slots.get(id).resize(0);
        OWNERS.remove(a.set.id,p);
        a.set.retry=0;
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event){
        if(event.getEntity() instanceof ServerPlayer p){detach(p);ChainPackets.close(p);}
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void clone(PlayerEvent.Clone event){
        if(event.getOriginal() instanceof ServerPlayer p){detach(p);ChainPackets.close(p);}
    }
    @SubscribeEvent public static void stopped(ServerStoppedEvent event){
        ACTIVE.clear();OWNERS.clear();ChainPackets.reset();
    }
    static DimensionsNet net(ServerPlayer p){
        var n=DimensionsNet.getPrimaryNetFromPlayer(p);
        return n!=null && ExchangeService.canAccess(p,n)?n:null;
    }
    private void refill(){
        long tick=player.serverLevel().getGameTime();
        if(set.refill==2 || tick<set.retry)return;
        set.retry=tick+40;
        if(set.totem()!=null)return;
        var n=net(player);
        var sample=Items.TOTEM_OF_UNDYING.getDefaultInstance();
        var key=new ItemStackKey(sample);
        boolean ok=false;
        String reason="未连接可访问的网络";
        if(n!=null){
            var storage=n.getUnifiedStorage();
            try(var ignored=Device.CHAIN_TOTEM.enter()){
                if(storage.getStackByKey(key).amount()>0)ok=storage.extract(key,1,false,false).amount()==1;
                if(!ok && set.refill==0 && com.zhuyuhang.beyondemc.knowledge.NetKnowledgeStore.knows(n,moze_intel.projecte.api.ItemInfo.fromStack(sample)))
                    ok=InterfaceWithdrawService.supplement(n,key,1,false)==1;
            }
            reason=set.refill==1?"没有实物图腾":!NetworkData.of(n).allows(Device.CHAIN_TOTEM)?"网络禁止图腾兑换":"缺少图腾，无法兑换或触及保底";
        }
        if(ok){
            set.entries.add(new Entry(ChainData.TOTEM,sample));
            ChainData.of(player).setDirty();
            set.status="";
            if(set.warned)player.displayClientMessage(Component.literal("维度饰链 · 图腾已补回"),true);
            set.warned=false;
        }else{
            set.status=reason;
            if(!set.warned)player.displayClientMessage(Component.literal("维度饰链 · "+reason),true);
            set.warned=true;
        }
    }
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void death(LivingDeathEvent event){
        if(!(event.getEntity() instanceof ServerPlayer p) || event.isCanceled())return;
        var a=ACTIVE.get(p);
        if(a==null)return;
        Entry t=a.set.totem();
        if(t!=null && t.item.is(Items.TOTEM_OF_UNDYING) && !event.getSource().is(DamageTypeTags.BYPASSES_INVULNERABILITY)
                && a.set.id.equals(ChainData.id(worn(p))) && p.getHealth()<=0
                && !NeoForge.EVENT_BUS.post(new LivingUseTotemEvent(p,event.getSource(),t.item.copy(),InteractionHand.OFF_HAND)).isCanceled()){
            event.setCanceled(true);
            a.set.remove(t);
            a.set.retry=p.serverLevel().getGameTime()+1;
            ChainData.of(p).setDirty();
            p.awardStat(Stats.ITEM_USED.get(Items.TOTEM_OF_UNDYING));
            CriteriaTriggers.USED_TOTEM.trigger(p,t.item);
            p.setHealth(1);
            p.removeAllEffects();
            p.addEffect(new MobEffectInstance(MobEffects.REGENERATION,900,1));
            p.addEffect(new MobEffectInstance(MobEffects.ABSORPTION,100,1));
            p.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE,800,0));
            p.level().broadcastEntityEvent(p,(byte)35);
        }else detach(p);
    }
}
