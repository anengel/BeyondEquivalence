package com.zhuyuhang.beyondemc.station;

import java.util.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.core.*;
import net.minecraft.nbt.*;
import net.minecraft.world.item.ItemStack;
import com.wintercogs.beyonddimensions.api.storage.key.IStackKey;

import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.Containers;
import com.wintercogs.beyonddimensions.common.init.*;
import com.wintercogs.beyonddimensions.api.storage.key.KeyAmount;

public final class PipeEntity extends BlockEntity {
    UUID line;
    int cuts;
    final Map<Direction,Port> ports=new EnumMap<>(Direction.class);
    public final int[] rings=new int[24];
    public int flow,sockets;
    // Keep the original active and inward bits. A third bank records outward
    // traffic independently so that a single arm can show both directions.
    static int inward(Direction d){return (1 | 1<<6)<<d.ordinal();}
    static int outward(Direction d){return (1 | 1<<12)<<d.ordinal();}
    public int flowDirection(Direction d){
        int bit=1<<d.ordinal();
        if((flow&bit)==0)return 0;
        if((flow&(bit<<6))==0)return 2;
        return (flow&(bit<<12))==0?1:3;
    }
    PipeWorld graph;

    public PipeEntity(BlockPos p,BlockState s){super(Station.PIPE_TYPE.get(),p,s);}
    @Override public void onLoad(){
        super.onLoad();
        if(level instanceof ServerLevel l){
            graph=PipeWorld.get(l);
            graph.nodes.put(worldPosition,this);
            graph.dirty=true;
        }
    }
    @Override public void setRemoved(){
        if(graph!=null && graph.nodes.remove(worldPosition,this))graph.dirty=true;
        super.setRemoved();
    }
    @Override public void onChunkUnloaded(){
        if(graph!=null && graph.nodes.remove(worldPosition,this))graph.dirty=true;
        super.onChunkUnloaded();
    }
    boolean cut(Direction d){return (cuts&(1<<d.ordinal()))!=0;}
    void changed(){
        setChanged();
        if(graph!=null)graph.dirty=true;
    }
    void visuals(int arms,int sockets){
        var state=getBlockState();
        for(var d:StationEntity.SIDES)state=state.setValue(PipeBlock.ARMS[d.ordinal()],(arms&(1<<d.ordinal()))!=0);
        if(state!=getBlockState())level.setBlock(worldPosition,state,2);
        int[] next=new int[24];
        for(var p:ports.values())if(!p.paused && (sockets & (1<<p.side.ordinal()))!=0)for(var c:p.config){
            int mode=p.mode(c.kind);
            next[p.side.ordinal()*4+c.kind]=mode==0?0:(c.color<<2)|mode;
        }
        if(this.sockets!=sockets || !Arrays.equals(rings,next)){
            this.sockets=sockets;
            System.arraycopy(next,0,rings,0,24);
            sync();
        }
    }
    void sync(){level.sendBlockUpdated(worldPosition,getBlockState(),getBlockState(),2);}
    @Override public CompoundTag getUpdateTag(HolderLookup.Provider a){
        var t=new CompoundTag();t.putIntArray("rings",rings);t.putInt("flow",flow);t.putInt("sockets",sockets);return t;
    }
    @Override public ClientboundBlockEntityDataPacket getUpdatePacket(){return ClientboundBlockEntityDataPacket.create(this);}
    @Override protected void saveAdditional(CompoundTag t,HolderLookup.Provider a){
        super.saveAdditional(t,a);
        if(line!=null)t.putUUID("line",line);
        t.putInt("cuts",cuts);
        for(var p:ports.values())t.put(p.side.getName(),p.save(a));
    }
    @Override protected void loadAdditional(CompoundTag t,HolderLookup.Provider a){
        super.loadAdditional(t,a);
        if(t.contains("rings")){
            int[] data=t.getIntArray("rings");
            if(data.length==24)System.arraycopy(data,0,rings,0,24);
            flow=t.getInt("flow");sockets=t.getInt("sockets");return;
        }
        line=t.hasUUID("line")?t.getUUID("line"):null;
        cuts=t.getInt("cuts");ports.clear();
        for(var d:StationEntity.SIDES)if(t.contains(d.getName())){
            var p=new Port(this,d);ports.put(d,p);
            p.read(t.getCompound(d.getName()),a);
        }
    }
    static class Port {
        final PipeEntity pipe;
        final Direction side;
        final BlockPos pos;
        final PipeConfig[] config=new PipeConfig[4];
        final int[] cursor=new int[4],dest=new int[4],nextTarget=new int[4],pulse=new int[4],pulseIn=new int[4];
        final PipeAccess.Arrivals[] arrivals=new PipeAccess.Arrivals[4];
        final long[] sent=new long[4],received=new long[4],lastOut=new long[4],lastIn=new long[4];
        boolean powered,paused,shared;
        UUID editor;
        String device="";
        int net=-1;
        BlockEntity seen;
        ItemStack pending=ItemStack.EMPTY;
        int pendingKind;
        Port(PipeEntity pipe,Direction d){
            this.pipe=pipe;side=d;pos=pipe.worldPosition.relative(d);
            for(int i=0;i<4;i++)config[i]=new PipeConfig(i);
        }
        StationEntity station(){return seen instanceof StationEntity s?s:null;}
        Face face(){return station().faces[side.getOpposite().ordinal()];}
        // A shared port is an authorized link, including while its station is off.
        // Never fall back to dormant manual filters on replacement or rebind.
        boolean active(){if(shared)return true;for(var c:config)if(c.mode!=0)return true;return false;}
        int mode(int k){
            if(!shared)return config[k].mode;
            if(station()==null || !station().armed || station().network!=net)return 0;
            return stationMode(k);
        }
        int stationMode(int k){
            var f=face();
            if(k==0)return (f.connection&Face.PIPE)!=0?f.direction:0;
            var ch=f.channels[k-1];
            return (ch.connection&Face.PIPE)!=0?ch.direction:0;
        }
        int rate(int k){
            int cap=config[k].rate;
            if(!shared || station()==null)return cap;
            var f=face();
            int limit=k==0?f.rate:f.channels[k-1].rate;
            return limit==0?cap:Math.min(cap,limit);
        }
        void confirm(UUID who,boolean share,String currentDevice){
            shared=share;editor=who;device=currentDevice;
            net=station()==null?-1:station().network;
            paused=false;Arrays.fill(pulse,0);Arrays.fill(pulseIn,0);
            Arrays.fill(nextTarget,0);Arrays.fill(arrivals,null);pipe.changed();
        }
        void pause(){if(!paused && active()){paused=true;pipe.changed();}}
        void hold(int k,IStackKey<?> key,int n){
            if(n<=0)return;
            pendingKind=k;
            if(k==0 && n<=((ItemStack)key.getReadOnlyStack()).getMaxStackSize())pending=(ItemStack)key.copyStackWithCount(n);
            else{
                pending=new ItemStack(BDItems.MATTER_COMPRESS_BALL.get());
                pending.set(BDDataComponents.ISTACK_SLOTS,List.of(new KeyAmount(key,n)));
            }
            pipe.setChanged();
            if(pipe.isRemoved())drop();
        }
        void drop(){
            if(pending.isEmpty())return;
            var p=pipe.worldPosition;
            Containers.dropItemStack(pipe.level,p.getX()+.5,p.getY()+.5,p.getZ()+.5,pending);
            pending=ItemStack.EMPTY;
        }
        CompoundTag save(HolderLookup.Provider a){
            var t=new CompoundTag();
            t.putString("device",device);t.putInt("net",net);t.putBoolean("pause",paused);
            t.putBoolean("shared",shared);
            if(editor!=null)t.putUUID("editor",editor);
            t.putBoolean("power",powered);t.putIntArray("pulse",pulse);t.putIntArray("pulseIn",pulseIn);
            for(var c:config){
                t.put("c"+c.kind,c.save(a));
                int flags=0;
                for(int j=0;j<c.rules[1].length;j++)if(c.rules[1][j]!=null && c.rules[1][j].filling)flags|=1<<j;
                t.putInt("fill"+c.kind,flags);
            }
            if(!pending.isEmpty()){t.put("pending",pending.save(a));t.putInt("kind",pendingKind);}
            return t;
        }
        void read(CompoundTag t,HolderLookup.Provider a){
            device=t.getString("device");net=t.getInt("net");paused=t.getBoolean("pause");
            shared=t.getBoolean("shared");
            editor=t.hasUUID("editor")?t.getUUID("editor"):null;powered=t.getBoolean("power");
            if(t.getIntArray("pulse").length==4)System.arraycopy(t.getIntArray("pulse"),0,pulse,0,4);
            // Older ports stored a single remaining allowance for both directions.
            int[] in=t.getIntArray("pulseIn");
            System.arraycopy(in.length==4?in:pulse,0,pulseIn,0,4);
            pending=ItemStack.parseOptional(a,t.getCompound("pending"));pendingKind=t.getInt("kind");
            for(int i=0;i<4;i++)try{
                var c=PipeConfig.read(i,t.getCompound("c"+i),a);config[i]=c;
                int flags=t.getInt("fill"+i);
                for(int j=0;j<c.rules[1].length;j++)if(c.rules[1][j]!=null)c.rules[1][j].filling=(flags&(1<<j))!=0;
            }catch(IllegalArgumentException ex){paused=true;}
        }
    }
}
