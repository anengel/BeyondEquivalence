package com.zhuyuhang.beyondemc.station;

import com.wintercogs.beyonddimensions.api.dimensionnet.DimensionsNet;
import com.wintercogs.beyonddimensions.common.block.entity.NetedBlockEntity;
import com.zhuyuhang.beyondemc.config.BeyondEmcConfig;
import com.zhuyuhang.beyondemc.emc.NetEmcAccessor;
import com.zhuyuhang.beyondemc.network.NetworkData;
import net.minecraft.core.*;
import com.wintercogs.beyonddimensions.api.storage.key.IStackKey;
import com.wintercogs.beyonddimensions.api.storage.key.KeyAmount;
import com.wintercogs.beyonddimensions.common.init.BDDataComponents;
import com.wintercogs.beyonddimensions.common.init.BDItems;
import net.minecraft.nbt.*;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.Containers;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;
import java.util.*;

import static com.zhuyuhang.beyondemc.station.Face.*;

public final class StationEntity extends BlockEntity {
    static final Direction[] SIDES=Direction.values();
    final Face[] faces=new Face[6];
    private final Port[] ports=new Port[6];
    private final State[] states=new State[6];
    int network=-1,revision;
    boolean armed;
    boolean busy;
    private ItemStack recovery=ItemStack.EMPTY;
    private int first;
    ItemStack pending=ItemStack.EMPTY;
    boolean raw;
    private static final class State {
        long send,receive,lastSend,lastReceive;
        int sendPulse,receivePulse,idle,skip,rule,highRule,source,prioritySource,destination;
        boolean powered;
        BitSet filling=new BitSet();
        String reason="等待";
    }

    public StationEntity(BlockPos pos,BlockState state){
        super(Station.TYPE.get(),pos,state);
        for(int i=0;i<6;i++){faces[i]=new Face();states[i]=new State();ports[i]=new Port(i);}
    }
    public int arrows(Direction d){return armed?faces[d.ordinal()].arrows():0;}
    public boolean configured(){
        for(var f:faces)if(f.resources || f.direction!=0 || Arrays.stream(f.in).anyMatch(Objects::nonNull)
                || Arrays.stream(f.out).anyMatch(Objects::nonNull))return true;
        return revision>1;
    }
    DimensionsNet network(){return network<0?null:DimensionsNet.getNetFromId(network);}
    void bind(DimensionsNet net){
        if(!clear())throw new IllegalArgumentException("请先让暂存物品回库");
        if(level instanceof net.minecraft.server.level.ServerLevel l)for(var d:SIDES){
            var pos=worldPosition.relative(d);
            if(l.hasChunkAt(pos) && l.getBlockEntity(pos) instanceof PipeEntity pipe){
                var port=pipe.ports.get(d.getOpposite());
                if(port!=null)port.pause();
                pipe.changed();
            }
        }
        network=net==null?-1:net.getId();
        armed=false;changed();
    }
    void changed(){changed(-1);}
    void changed(int edited){
        revision++;
        for(int i=0;i<6;i++){
            if(edited>=0 && edited!=i)continue;
            faces[i].refresh();
            faces[i].index();
            boolean powered=states[i].powered;
            states[i]=new State();
            states[i].powered=powered;
            if(level instanceof net.minecraft.server.level.ServerLevel server){
                var neighbor=worldPosition.relative(SIDES[i]);
                if(server.hasChunkAt(neighbor) && server.getBlockEntity(neighbor) instanceof PipeEntity pipe){
                    var port=pipe.ports.get(SIDES[i].getOpposite());
                    if(port!=null && port.shared && pipe.graph!=null)pipe.graph.dirty=true;
                }
            }
        }
        setChanged();
        if(level!=null){
            level.invalidateCapabilities(worldPosition);
            level.sendBlockUpdated(worldPosition,getBlockState(),getBlockState(),3);
        }
    }
    CompoundTag templates(HolderLookup.Provider access){
        var t=new CompoundTag();var list=new ListTag();
        for(var f:faces)list.add(f.save(access));
        t.put("templates",list);return t;
    }
    void restoreTemplates(CompoundTag t,HolderLookup.Provider access){
        var list=t.getList("templates",10);
        for(int i=0;i<Math.min(6,list.size());i++){
            try{faces[i]=Face.read(list.getCompound(i),access);}
            catch(IllegalArgumentException bad){faces[i]=new Face();}
        }
    }
    @Override protected void saveAdditional(CompoundTag t,HolderLookup.Provider access){
        super.saveAdditional(t,access);
        t.merge(templates(access));t.putInt("network",network);t.putBoolean("armed",armed);
        t.putInt("revision",revision);
        if(!recovery.isEmpty())t.put("recovery",recovery.save(access));
        if(!pending.isEmpty()){t.put("pending",pending.save(access));t.putBoolean("raw",raw);}
        for(int i=0;i<6;i++){
            var state=states[i];
            if(faces[i].resources)for(var c:faces[i].channels)c.savePulse(t,"c"+i+c.kind);
            t.putBoolean("powered"+i,state.powered);
            t.putInt("pulseOut"+i,state.sendPulse);
            t.putInt("pulseIn"+i,state.receivePulse);
            t.putLongArray("fillingBits"+i,state.filling.toLongArray());
        }
    }
    @Override protected void loadAdditional(CompoundTag t,HolderLookup.Provider access){
        super.loadAdditional(t,access);
        armed=t.getBoolean("armed");
        if(t.contains("arrows")){
            for(int i=0;i<6;i++)faces[i].direction=(t.getInt("arrows")>>(i*2))&3;
            return;
        }
        network=t.contains("network")?t.getInt("network"):-1;
        revision=t.getInt("revision");
        recovery=ItemStack.parseOptional(access,t.getCompound("recovery"));
        pending=ItemStack.parseOptional(access,t.getCompound("pending"));raw=t.getBoolean("raw");
        restoreTemplates(t,access);
        for(int i=0;i<6;i++){
            var state=states[i];
            if(faces[i].resources)for(var c:faces[i].channels)c.loadPulse(t,"c"+i+c.kind);
            state.powered=t.getBoolean("powered"+i);
            state.sendPulse=t.getInt("pulseOut"+i);
            state.receivePulse=t.getInt("pulseIn"+i);
            state.filling=BitSet.valueOf(t.contains("fillingBits"+i)?t.getLongArray("fillingBits"+i)
                    :new long[]{Integer.toUnsignedLong(t.getInt("filling"+i))});
        }
    }
    @Override public CompoundTag getUpdateTag(HolderLookup.Provider access){
        var t=new CompoundTag();int value=0;
        for(int i=0;i<6;i++)value|=faces[i].arrows()<<(i*2);
        t.putInt("arrows",value);t.putBoolean("armed",armed);return t;
    }
    @Override public ClientboundBlockEntityDataPacket getUpdatePacket(){return ClientboundBlockEntityDataPacket.create(this);}
    boolean clear(){return pending.isEmpty() && recovery.isEmpty();}
    boolean exposes(Direction d,int kind){
        if(d==null)return false;
        var c=faces[d.ordinal()].channels[kind];
        return armed && c.direction!=0 && (c.connection&PIPE)!=0;
    }
    boolean resourceReady(){
        return !busy && armed && !isRemoved() && clear() && level!=null && !level.isClientSide && network>=0;
    }
    // Only create a recovery ball when the network actually rejects an already extracted stack.
    void returnResource(DimensionsNet net,IStackKey<?> key,long amount){
        long rest=net.getUnifiedStorage().insert(key,amount,false).amount();
        if(rest>0){
            recovery=new ItemStack(BDItems.MATTER_COMPRESS_BALL.get());
            recovery.set(BDDataComponents.ISTACK_SLOTS,List.of(new KeyAmount(key,rest)));
            setChanged();
        }
    }
    private void retryResource(DimensionsNet net){
        var entries=recovery.get(BDDataComponents.ISTACK_SLOTS);
        if(entries==null || entries.size()!=1)return;
        var k=entries.getFirst();
        long rest=k.key() instanceof com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey item
                ?k.amount()-Transfer.insert(net,item.copyStackWithCount(k.amount()),true,false)
                :net.getUnifiedStorage().insert(k.key(),k.amount(),false).amount();
        if(rest==k.amount())return;
        if(rest==0)recovery=ItemStack.EMPTY;
        else recovery.set(BDDataComponents.ISTACK_SLOTS,List.of(new KeyAmount(k.key(),rest)));
        setChanged();
    }
    void dropPending(){
        if(!recovery.isEmpty()){
            Containers.dropItemStack(level,worldPosition.getX()+.5,worldPosition.getY()+.5,worldPosition.getZ()+.5,recovery);
            recovery=ItemStack.EMPTY;
        }
        if(!pending.isEmpty()){
            Containers.dropItemStack(level,worldPosition.getX()+.5,worldPosition.getY()+.5,worldPosition.getZ()+.5,pending);
            pending=ItemStack.EMPTY;
        }
    }
    void returnStock(DimensionsNet net,ItemStack s,boolean physical){
        int n=Transfer.insert(net,s,physical,false);
        if(n<s.getCount()){
            if(physical && s.getCount()-n>s.getMaxStackSize()){
                recovery=new ItemStack(BDItems.MATTER_COMPRESS_BALL.get());
                recovery.set(BDDataComponents.ISTACK_SLOTS,List.of(new KeyAmount(
                        new com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey(s),s.getCount()-n)));
                setChanged();return;
            }
            pending=s.copyWithCount(s.getCount()-n);
            raw=physical;setChanged();
        }
    }
    public IItemHandler port(Direction d){return ports[d.ordinal()];}
    boolean available(int i){
        return !busy && armed && !isRemoved() && clear() && level!=null && !level.isClientSide && network>=0
                && (faces[i].connection&PIPE)!=0;
    }
    int allowed(int i,boolean output,int n){
        var f=faces[i];var s=states[i];
        if((f.direction&(output?SEND:RECEIVE))==0)return 0;
        return switch(f.redstone){
            case 1 -> powered(i)?n:0;
            case 2 -> powered(i)?0:n;
            case 3 -> Math.min(n,output?s.sendPulse:s.receivePulse);
            default -> n;
        };
    }
    boolean powered(int i){
        int input=faces[i].signalInput;
        if(input==0)return level.hasNeighborSignal(worldPosition);
        var side=SIDES[input-1];
        return level.hasSignal(worldPosition.relative(side),side);
    }
    void moved(int i,boolean output,int n){
        if(n<=0)return;
        var s=states[i];s.reason="运行中";s.skip=s.idle=0;
        if(output)s.send+=n;else s.receive+=n;
        if(faces[i].redstone==3){
            if(output)s.sendPulse-=n;else s.receivePulse-=n;
            setChanged();
        }
    }
    CompoundTag status(){
        var t=new CompoundTag();
        for(int i=0;i<6;i++){
            var s=states[i];var row=new CompoundTag();
            row.putString("why",!armed?"未启用":!clear()?"等待回库":faces[i].direction==0?"关闭":s.reason);
            if(faces[i].resources)for(var c:faces[i].channels)c.report(row);
            row.putLong("out",s.lastSend);row.putLong("in",s.lastReceive);
            t.put(""+i,row);
        }
        return t;
    }

    private final class Port implements IItemHandler {
        final int side;
        Port(int side){this.side=side;}
        public int getSlots(){return faces[side].out.length+1;}
        public int getSlotLimit(int slot){return 64;}
        public boolean isItemValid(int slot,ItemStack stack){
            return slot==faces[side].out.length && available(side) && faces[side].receiver(stack)!=null;
        }
        public ItemStack getStackInSlot(int slot){return extractItem(slot,64,true);}
        public ItemStack insertItem(int slot,ItemStack stack,boolean simulate){
            if(stack.isEmpty() || !isItemValid(slot,stack))return stack;
            int n=allowed(side,false,Math.min(stack.getCount(),stack.getMaxStackSize()));
            if(n<=0)return stack;
            var net=network();if(net==null)return stack;
            busy=true;
            try{
                var rule=faces[side].receiver(stack);
                int got=Transfer.insert(net,stack.copyWithCount(n),rule.physical,simulate);
                if(!simulate)moved(side,false,got);
                return stack.copyWithCount(stack.getCount()-got);
            }finally{busy=false;}
        }
        public ItemStack extractItem(int slot,int amount,boolean simulate){
            if(slot<0 || slot>=faces[side].out.length || amount<=0 || !available(side))return ItemStack.EMPTY;
            var rule=faces[side].out[slot];
            if(rule==null)return ItemStack.EMPTY;
            int want=allowed(side,true,Math.min(amount,rule.item.getMaxStackSize()));
            if(want<=0)return ItemStack.EMPTY;
            var net=network();if(net==null)return ItemStack.EMPTY;
            busy=true;
            try{
                int n=Transfer.offer(net,rule,want,simulate,null,0,StationEntity.this);
                if(!simulate)moved(side,true,n);
                return rule.item.copyWithCount(n);
            }finally{busy=false;}
        }
    }

    public void work(){
        if(level==null || level.isClientSide || busy)return;
        if(!armed && clear())return;
        var net=network();
        if(net==null){for(var state:states)state.reason="网络离线";return;}
        busy=true;
        try{
            if(!clear()){
                if(!recovery.isEmpty())retryResource(net);
                if(!pending.isEmpty())pending.shrink(Transfer.insert(net,pending,raw,false));
                setChanged();
                if(!clear() || !armed)return;
            }
            int cap=BeyondEmcConfig.stationRate(),send=cap,receive=cap,next=-1;
            for(int x=0;x<6;x++){
                int i=(first+x)%6;
                var f=faces[i];var s=states[i];
                if(level.getGameTime()%20==0){
                    s.lastSend=s.send;s.lastReceive=s.receive;s.send=s.receive=0;
                }
                if(f.direction==0 && !f.resources)continue;
                if(f.redstone==3){
                    boolean on=powered(i);
                    if(on!=s.powered){
                        if(on){
                            s.sendPulse=s.receivePulse=f.batch;s.skip=0;
                            if(f.resources)for(var c:f.channels)c.pulse();
                        }
                        s.powered=on;setChanged();
                    }
                }
                if(f.resources){
                    for(var c:f.channels)if(c.direction!=0){
                        c.work(this,i,net);
                        if(!clear())return;
                    }
                    if(f.direction==0)continue;
                }
                if(allowed(i,true,1)+allowed(i,false,1)==0){s.reason="红石暂停";continue;}
                if((f.connection&ACTIVE)==0){if(s.send+s.receive==0)s.reason="等待管道";continue;}
                if(s.skip>0){s.skip--;continue;}
                int limit=f.rate==0?cap:Math.min(cap,f.rate);
                int a=allowed(i,true,Math.min(send,limit)),b=allowed(i,false,Math.min(receive,limit));
                if(a+b==0)continue;
                var pos=worldPosition.relative(SIDES[i]);
                if(!level.hasChunkAt(pos)){s.reason="区块未加载";continue;}
                var be=level.getBlockEntity(pos);
                if(be instanceof StationEntity || be instanceof NetedBlockEntity){s.reason="防回流";continue;}
                var h=level.getCapability(Capabilities.ItemHandler.BLOCK,pos,SIDES[i].getOpposite());
                if(h==null || h.getSlots()==0){s.reason="无相邻容器";s.skip=10;continue;}
                int delivered=a>0?send(net,f,s,h,a):0;
                moved(i,true,delivered);send-=delivered;
                int taken=b>0 && clear()?collect(net,f,s,h,b):0;
                moved(i,false,taken);receive-=taken;
                if(next<0 && (send==0 || receive==0))next=(i+1)%6;
                if(delivered+taken==0)s.skip=Math.min(19,++s.idle);
                if(!clear())break;
            }
            first=next<0?(first+1)%6:next;
        }finally{busy=false;}
    }

    private static long count(IItemHandler h,Rule rule){
        long n=0;
        for(int i=0;i<h.getSlots();i++){
            var item=h.getStackInSlot(i);
            if(rule.matches(item))n+=item.getCount();
        }
        return n;
    }
    private int send(DimensionsNet net,Face f,State s,IItemHandler h,int limit){
        int total=0,checks=0,slots=h.getSlots();
        if(f.sendSlots==null)f.index();
        s.reason="未设送料";
        for(boolean high:new boolean[]{true,false}){
            var indices=high?f.highSlots:f.normalSlots;
            int start=high?s.highRule:s.rule;
            // Rotate even past out-of-stock and already-full targets.
            for(int k=0;k<Math.min(128,indices.length);k++){
                int cursor=(start+k)%indices.length;
                if(high)s.highRule=cursor+1;else s.rule=cursor+1;
                int idx=indices[cursor];
                Rule r=f.out[idx];
                int remaining=limit-total,deficit=0;
                if(r.target>0){
                    long now=count(h,r);
                    boolean before=s.filling.get(idx);
                    if(now>=r.target)s.filling.clear(idx);
                    if(now<(r.low==0?r.target:r.low))s.filling.set(idx);
                    if(before!=s.filling.get(idx))setChanged();
                    if(!s.filling.get(idx)){s.reason="库存充足";continue;}
                    deficit=r.target-(int)now;
                    remaining=Math.min(remaining,deficit);
                }
                int misses=0,available=0;
                while(remaining>0 && misses<slots && checks++<Math.min(2048,256+limit/16)){
                    if(available==0)available=Transfer.offer(net,r,Math.min(remaining,r.item.getMaxStackSize()),true,null,0,this);
                    int n=available;
                    if(n==0){
                        s.reason=r.buy && NetEmcAccessor.getEmc(net)<=NetworkData.of(net).reserve()?"余额触及保底":"库存不足或禁止兑换";
                        break;
                    }
                    int j=Math.floorMod(s.destination++,slots);
                    var offered=r.item.copyWithCount(n);
                    int accepted=n-Math.clamp(h.insertItem(j,offered,true).getCount(),0,n);
                    if(accepted<=0){s.reason="对方已满或拒收";misses++;continue;}
                    int moved=Transfer.offer(net,r,accepted,false,h,j,this);
                    if(moved==0){s.reason="对方拒收";break;}
                    available=0;remaining-=moved;total+=moved;misses=0;
                    if(r.target>0 && (deficit-=moved)==0){
                        // Clear the latch immediately. The machine may consume one item
                        // before we get to observe the full target on the next tick.
                        s.filling.clear(idx);
                        setChanged();
                    }
                    if(total>=limit || !clear())return total;
                }
                if(checks>=Math.min(2048,256+limit/16))return total;
                if(!clear())return total;
            }
        }
        return total;
    }
    private int collect(DimensionsNet net,Face f,State s,IItemHandler h,int limit){
        int total=0,slots=h.getSlots();
        if(f.receiveSlots==null)f.index();
        boolean prioritize=f.prioritized;
        if(f.direction==RECEIVE)s.reason="无匹配物品";
        // A keep rule needs one count per transfer pass, not one full scan per stack.
        Map<Rule,Long> counts=null;
        for(int p=prioritize?1:0;p>=0;p--){
            int misses=0,checks=0;
            while(total<limit && misses<slots && checks++<Math.min(2048,256+limit/16)){
                int j=Math.floorMod(p==1?s.prioritySource++:s.source++,slots);
                var stack=h.getStackInSlot(j);
                misses++;
                var r=f.receiver(stack);
                if(r==null || r.priority!=(p==1))continue;
                int n=Math.min(limit-total,stack.getMaxStackSize());
                if(r.keep>0){
                    if(counts==null)counts=new IdentityHashMap<>();
                    long present=counts.computeIfAbsent(r,key->count(h,key));
                    n=(int)Math.min(n,Math.max(0,present-r.keep));
                }
                if(n<=0)continue;
                var preview=h.extractItem(j,n,true);
                if(preview.isEmpty() || !ItemStack.isSameItemSameComponents(stack,preview))continue;
                int accepted=Transfer.insert(net,preview,r.physical,true);
                if(accepted==0){s.reason="网络已满";continue;}
                var got=h.extractItem(j,accepted,false);
                if(got.isEmpty())continue;
                if(!ItemStack.isSameItemSameComponents(preview,got)){
                    pending=got.copy();raw=true;setChanged();break;
                }
                if(counts!=null){
                    for(var e:counts.entrySet())if(e.getKey().matches(got))e.setValue(e.getValue()-got.getCount());
                }
                int received=Transfer.insert(net,got,r.physical,false);
                total+=received;
                if(received<got.getCount()){
                    pending=got.copyWithCount(got.getCount()-received);raw=r.physical;setChanged();break;
                }
                misses=0;
            }
            if(!clear())break;
        }
        return total;
    }
}
