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
    public int flow;
    long lastFlow=-100;
    int lastMask;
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
    void visuals(int arms){
        var state=getBlockState();
        for(var d:StationEntity.SIDES)state=state.setValue(PipeBlock.ARMS[d.ordinal()],(arms&(1<<d.ordinal()))!=0);
        if(state!=getBlockState())level.setBlock(worldPosition,state,2);
        int[] next=new int[24];
        for(var p:ports.values())if(!p.paused && !cut(p.side))for(var c:p.config)
            next[p.side.ordinal()*4+c.kind]=c.mode==0?0:(c.color<<2)|c.mode;
        if(!Arrays.equals(rings,next)){
            System.arraycopy(next,0,rings,0,24);
            sync();
        }
    }
    void sync(){level.sendBlockUpdated(worldPosition,getBlockState(),getBlockState(),2);}
    @Override public CompoundTag getUpdateTag(HolderLookup.Provider a){
        var t=new CompoundTag();t.putIntArray("rings",rings);t.putInt("flow",flow);return t;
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
            flow=t.getInt("flow");return;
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
        final int[] cursor=new int[4],dest=new int[4],pulse=new int[4];
        final long[] sent=new long[4],received=new long[4],lastOut=new long[4],lastIn=new long[4];
        boolean powered,paused;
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
        boolean active(){for(var c:config)if(c.mode!=0)return true;return false;}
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
            if(editor!=null)t.putUUID("editor",editor);
            t.putBoolean("power",powered);t.putIntArray("pulse",pulse);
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
            editor=t.hasUUID("editor")?t.getUUID("editor"):null;powered=t.getBoolean("power");
            if(t.getIntArray("pulse").length==4)System.arraycopy(t.getIntArray("pulse"),0,pulse,0,4);
            pending=ItemStack.parseOptional(a,t.getCompound("pending"));pendingKind=t.getInt("kind");
            for(int i=0;i<4;i++)try{
                var c=PipeConfig.read(i,t.getCompound("c"+i),a);config[i]=c;
                int flags=t.getInt("fill"+i);
                for(int j=0;j<c.rules[1].length;j++)if(c.rules[1][j]!=null)c.rules[1][j].filling=(flags&(1<<j))!=0;
            }catch(IllegalArgumentException ex){paused=true;}
        }
    }
}
