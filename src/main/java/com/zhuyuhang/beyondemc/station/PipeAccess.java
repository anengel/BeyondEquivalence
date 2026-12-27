package com.zhuyuhang.beyondemc.station;

import java.util.*;
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey;
import net.minecraft.core.*;
import net.minecraft.server.level.*;
import net.minecraft.world.item.ItemStack;
import com.wintercogs.beyonddimensions.api.storage.key.IStackKey;

import com.wintercogs.beyonddimensions.api.capability.helper.wrapper.IStackHandlerWrapper;
import com.wintercogs.beyonddimensions.api.storage.key.KeyAmount;
import com.wintercogs.beyonddimensions.common.init.BDDataComponents;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;
import static com.zhuyuhang.beyondemc.station.PipeEntity.Port;

/** A capability is valid for a single scheduling pass only. */
final class PipeAccess {
    final Port port;
    final PipeConfig config;
    final int kind,side,rate;
    final StationEntity station;
    final IItemHandler items;
    final IStackHandlerWrapper<Object> media;
    final int slots;
    private PipeDemand demand;
    private Map<PipeConfig.Entry,Long> counts;
    int remainingOut,remainingIn;
    static final ResourceChannel[] ADAPTERS={null,new ResourceChannel(0),new ResourceChannel(1),new ResourceChannel(2)};
    @SuppressWarnings("unchecked")
    PipeAccess(ServerLevel l,Port p,int k,int cap){
        port=p;config=p.config[k];kind=k;
        station=p.station();
        var face=p.side.getOpposite();side=face.ordinal();
        items=k==0?l.getCapability(Capabilities.ItemHandler.BLOCK,p.pos,face):null;
        media=k!=0?(IStackHandlerWrapper<Object>)ADAPTERS[k].neighbor(l,p.pos,face):null;
        slots=items!=null?items.getSlots():media!=null?media.getSlots():0;
        rate=p.rate(k);
        remainingOut=Math.min(cap,rate);
        remainingIn=!p.shared && config.mode==2?cap:remainingOut;
        if(!p.shared && config.signal==3){
            remainingOut=Math.min(cap,p.pulse[k]);
            remainingIn=Math.min(cap,p.pulseIn[k]);
        }
    }
    PipeConfig.Entry rule(int direction,IStackKey<?> key){
        // Follow constrains destinations for our output, never our own return path.
        if(direction==0 && follows() && port.mode(0)==3 && acceptsInput(key))return null;
        // The station's own handler checks the exact stack and excludes its
        // outputs on input. An extra "match all" pipe filter would block duplex.
        if(port.shared)return PipeConfig.ANY;
        if(config.mode==3 && !config.follows()){
            // Explicit lists beat broad filters. Keep extraction precedence for
            // the same resource explicitly listed in both directions.
            if(direction==1 && config.filter[0]==1 && config.match(0,key)!=null)return null;
            if(direction==0 && config.filter[0]!=1 && config.filter[1]==1 && config.match(1,key)!=null)return null;
        }
        return config.match(direction,key);
    }
    boolean follows(){
        return kind==0 && (port.shared?port.face().follow!=0:config.follows());
    }
    boolean whitelist(){
        return kind==0 && (!port.shared && config.filter[1]==1 ||
                station!=null && port.face().filter==0);
    }
    private boolean acceptsInput(IStackKey<?> key){
        return whitelist() && (port.shared || config.match(1,key)!=null)
                && (station==null || port.face().receiver((ItemStack)key.getReadOnlyStack())!=null);
    }
    int sourceSlots(List<PipeAccess> targets){
        if(kind!=0 || station==null)return slots;
        if(!station.available(side) || station.allowed(side,true,1)==0)return 0;
        var face=port.face();
        if(follows() && face.follow!=0){
            demand=new PipeDemand(station,targets);
            return demand.size();
        }
        if(face.sendSlots==null)face.index();
        return face.sendSlots.length;
    }
    // Broad duplex filters can match both directions. Remember actual arrivals
    // only while the resource is still visible at this port. Use the existing
    // extraction cursor so an idle or very large inventory needs no extra scan.
    static final class Arrivals {
        private final LinkedHashMap<IStackKey<?>,Integer> seen=new LinkedHashMap<>();
        void mark(IStackKey<?> key,int cursor,int slots){
            seen.putLast(key,cursor);
            // A sink may keep accepting new types with no eligible return
            // route, in which case its extraction cursor never advances.
            while(seen.size()>slots)seen.pollFirstEntry();
        }
        boolean returning(KeyAmount row,int cursor,int slots){
            while(!seen.isEmpty() && Integer.compareUnsigned(cursor-seen.firstEntry().getValue(),slots)>0)
                seen.pollFirstEntry();
            if(row==null || row.amount()<=0 || !seen.containsKey(row.key()))return false;
            mark(row.key(),cursor,slots);
            return true;
        }
    }
    void delivered(IStackKey<?> key){
        if(config.mode!=3 || config.filter[0]==1 || config.filter[1]==1 || follows())return;
        if(port.arrivals[kind]==null)port.arrivals[kind]=new Arrivals();
        port.arrivals[kind].mark(key,port.cursor[kind],slots);
    }
    KeyAmount outgoing(int slot){
        var row=at(slot);
        var arrivals=port.arrivals[kind];
        return arrivals!=null && arrivals.returning(row,port.cursor[kind],slots)?null:row;
    }
    KeyAmount at(int i){
        if(kind==0){
            if(station!=null){
                if(!station.available(side))return null;
                if(demand!=null)return demand.at(i);
                var f=station.faces[side];
                var r=f.out[f.sendSlots[i]];
                return r==null?null:new KeyAmount(new ItemStackKey(r.item),PipeConfig.MAX);
            }
            var s=items.getStackInSlot(i);
            return s.isEmpty()?null:new KeyAmount(new ItemStackKey(s),s.getCount());
        }
        var stack=media.getStackInSlot(i);
        var key=ADAPTERS[kind].identify(stack);
        return key==null?null:key.fromStackObject(stack);
    }
    long stock(PipeConfig.Entry e,IStackKey<?> key){
        if(station!=null){
            var net=station.network();
            return net==null?0:net.getUnifiedStorage().getStackByKey(key).amount();
        }
        // An incomplete count cannot safely drive a reserve or refill target.
        if(slots>4096)return -1;
        if(counts==null)counts=new IdentityHashMap<>();
        var known=counts.get(e);
        if(known!=null)return known;
        long total=0;
        for(int i=0;i<slots;i++){
            var row=at(i);
            if(row!=null && e.matches(kind,row.key()))total+=Math.clamp(row.amount(),0,PipeConfig.MAX);
        }
        counts.put(e,total);
        return total;
    }
    void change(IStackKey<?> key,int delta){
        if(counts!=null)for(var entry:counts.entrySet())
            if(entry.getKey().matches(kind,key))entry.setValue(entry.getValue()+delta);
    }
    int accept(IStackKey<?> key,int n,boolean sim){
        if(n<=0)return 0;
        if(kind!=0)return n-Math.clamp(media.insert(key.copyStackWithCount(n),sim),0,n);
        var stack=(ItemStack)key.copyStackWithCount(n);
        if(station!=null){
            if(!station.available(side))return 0;
            var rule=station.faces[side].receiver(stack);
            var net=station.network();
            if(rule==null || net==null)return 0;
            int limit=station.allowed(side,false,n);
            if(limit<=0)return 0;
            station.busy=true;
            try{
                int got=Transfer.insert(net,stack.copyWithCount(limit),rule.physical,sim);
                if(!sim)station.moved(side,false,got);
                return got;
            }finally{station.busy=false;}
        }
        for(int j=0;j<Math.min(32,slots);j++){
            int slot=Math.floorMod(port.dest[kind],slots);
            int inserted=n-Math.clamp(items.insertItem(slot,stack,sim).getCount(),0,n);
            if(inserted>0)return inserted;
            port.dest[kind]++;
        }
        return 0;
    }
    int stationSend(ItemStack item,PipeAccess dest,int max,int keep){
        if(!station.available(side))return 0;
        var face=station.faces[side];
        var r=face.sender(item);var net=station.network();
        if(net==null || r==null && demand==null)return 0;
        var rule=new Face.Rule(item);
        rule.buy=(demand==null || face.follow==2) && (r==null || r.buy) && (dest.station==null || config.cross);
        rule.keep=Math.max(keep,r==null?0:r.keep);
        int limit=station.allowed(side,true,max);
        if(limit<=0)return 0;
        station.busy=true;
        try{
            int n=Transfer.offer(net,rule,limit,true,null,0,station);
            var key=new ItemStackKey(item);
            n=dest.accept(key,n,true);
            if(n==0 || port.pipe.graph.dirty)return 0;
            int sent=Transfer.deliver(net,rule,n,station,stack->dest.accept(key,stack.getCount(),false));
            station.moved(side,true,sent);
            return sent;
        }finally{station.busy=false;}
    }
    int send(int i,KeyAmount row,PipeAccess dest,int n,int keep){
        var key=row.key();
        if(kind==0){
            var s=(ItemStack)key.getReadOnlyStack();
            if(station==null || dest.station==null || s.has(BDDataComponents.ISTACK_SLOTS))n=Math.min(n,s.getMaxStackSize());
            if(station!=null)return stationSend(s,dest,n,keep);
            var preview=items.extractItem(i,n,true);
            if(!ItemStack.isSameItemSameComponents(preview,s))return 0;
            n=Math.min(n,preview.getCount());
        }else n=Math.clamp(media.extract(key.copyStackWithCount(n),true),0,n);
        n=dest.accept(key,n,true);
        if(n==0 || port.pipe.graph.dirty)return 0;
        if(kind==0){
            var stack=items.extractItem(i,n,false);
            if(stack.isEmpty())return 0;
            if(!ItemStack.isSameItemSameComponents(stack,(ItemStack)key.getReadOnlyStack())){
                port.hold(0,new ItemStackKey(stack),stack.getCount());return 0;
            }
            n=stack.getCount();
        }else n=Math.clamp(media.extract(key.copyStackWithCount(n),false),0,n);
        int actual=port.pipe.graph.dirty?0:dest.accept(key,n,false);
        if(actual<n)refund(key,n-actual);
        return actual;
    }
    void refund(IStackKey<?> key,int n){
        if(station!=null && station.network()!=null){
            station.returnResource(station.network(),key,n);return;
        }
        var l=port.pipe.getLevel();
        boolean valid=!port.pipe.isRemoved() && l.hasChunkAt(port.pos) && port.seen==l.getBlockEntity(port.pos);
        int returned=slots>0 && valid?accept(key,n,false):0;
        port.hold(kind,key,n-returned);
    }
    void retry(){
        if(slots==0 || station!=null)return;
        var s=port.pending;
        if(kind==0){
            int n=accept(new ItemStackKey(s),s.getCount(),false);
            if(n>0){s.shrink(n);port.pipe.setChanged();}
        }else{
            var rows=s.get(BDDataComponents.ISTACK_SLOTS);
            if(rows==null || rows.size()!=1)return;
            var r=rows.getFirst();
            int n=accept(r.key(),(int)r.amount(),false);
            if(n>0){
                port.pending=ItemStack.EMPTY;port.hold(kind,r.key(),(int)r.amount()-n);
                port.pipe.setChanged();
            }
        }
    }
}
