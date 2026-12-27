package com.zhuyuhang.beyondemc.station;

import com.wintercogs.beyonddimensions.api.dimensionnet.DimensionsNet;
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey;
import com.zhuyuhang.beyondemc.craft.Workshop;
import com.zhuyuhang.beyondemc.exchange.ExchangeService;
import com.zhuyuhang.beyondemc.knowledge.NetKnowledgeStore;
import java.lang.ref.WeakReference;
import java.util.*;
import net.minecraft.core.Direction;
import net.minecraft.nbt.*;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.*;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

public final class StationPackets {
    // Tag.sizeInBytes estimates heap use, not the encoded payload. Count the
    // actual wire bytes so a page of named or enchanted items stays editable.
    public static boolean fits(CompoundTag data){
        var buf=new net.minecraft.network.FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
        try{
            buf.writeNbt(data);
            return buf.readableBytes()<=28_000;
        }finally{buf.release();}
    }
    public static final int POLL=0,VIEW=1,SAVE=2,ARM=3,BIND=4,COPY=5,PASTE=6,SUPPLY=7,CATALOG=8,ROUTING=9;
    public record Request(CompoundTag t) implements CustomPacketPayload {
        static final Type<Request> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("beyondemc","station_request"));
        static final StreamCodec<RegistryFriendlyByteBuf,Request> CODEC=ByteBufCodecs.COMPOUND_TAG.map(Request::new,Request::t).cast();
        public Type<Request> type(){return TYPE;}
    }
    public record Reply(CompoundTag t) implements CustomPacketPayload {
        static final Type<Reply> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("beyondemc","station_view"));
        static final StreamCodec<RegistryFriendlyByteBuf,Reply> CODEC=ByteBufCodecs.COMPOUND_TAG.map(Reply::new,Reply::t).cast();
        public Type<Reply> type(){return TYPE;}
    }
    private record Session(long id,WeakReference<StationEntity> ref,WeakReference<PipeEntity.Port> link){}
    private static final Map<ServerPlayer,Session> sessions=new WeakHashMap<>();
    private static final Map<ServerPlayer,CompoundTag> clips=new WeakHashMap<>();
    private static final Map<ServerPlayer,Integer> catalogueTicks=new WeakHashMap<>();

    public static void register(PayloadRegistrar r){
        r.playToServer(Request.TYPE,Request.CODEC,(p,c)->c.enqueueWork(()->{
            if(c.player() instanceof ServerPlayer sp)handle(sp,p.t);
        }));
        r.playToClient(Reply.TYPE,Reply.CODEC,(p,c)->c.enqueueWork(()->com.zhuyuhang.beyondemc.client.StationScreen.accept(p.t)));
    }
    static boolean manager(ServerPlayer p,DimensionsNet net){
        return net!=null && (net.isOwner(p)||net.isManager(p));
    }
    private static DimensionsNet access(ServerPlayer p,StationEntity be){
        var n=be.network();
        if(n==null)n=DimensionsNet.getNetFromPlayer(p);
        return n!=null && ExchangeService.canAccess(p,n)?n:null;
    }
    static void open(ServerPlayer p,StationEntity be,Direction side){
        open(p,be,side,null);
    }
    static void openLinked(ServerPlayer p,PipeEntity.Port port){
        open(p,port.station(),port.side.getOpposite(),port);
    }
    private static void open(ServerPlayer p,StationEntity be,Direction side,PipeEntity.Port link){
        var net=access(p,be);
        if(p.isSpectator() || net==null){p.displayClientMessage(Component.literal("请先加入对应的维度网络"),true);return;}
        var s=new Session(p.getRandom().nextLong(),new WeakReference<>(be),link==null?null:new WeakReference<>(link));
        sessions.put(p,s);
        var msg=view(p,be,net,s.id,side.ordinal(),true,0);
        if(link!=null){
            msg.putInt("pipeSide",side.ordinal());
            msg.putBoolean("shared",link.shared);
        }
        msg.putBoolean("open",true);
        send(p,msg);
    }
    static void send(ServerPlayer p,CompoundTag msg){PacketDistributor.sendToPlayer(p,new Reply(msg));}
    private static CompoundTag view(ServerPlayer p,StationEntity be,DimensionsNet net,long id,int side,boolean full,int page){
        var msg=new CompoundTag();msg.putLong("session",id);
        msg.putInt("net",be.network);msg.putBoolean("manager",manager(p,net));
        msg.putBoolean("armed",be.armed);msg.put("stats",be.status());
        msg.putInt("rev",be.revision);
        if(full){
            var face=be.faces[side];
            page=Math.clamp(page,0,face.pages());
            msg.putInt("page",page);msg.putInt("pages",face.pages());
            msg.putInt("side",side);msg.put("face",face.page(p.registryAccess(),page));
        }
        var clip=clips.get(p);
        if(clip!=null)msg.putInt("clip",clip.contains("templates")?2:1);
        sendModes(be,msg);
        return msg;
    }
    static void sendModes(StationEntity be,CompoundTag msg){
        for(int i=0;i<6;i++)msg.putInt("dir"+i,be.faces[i].arrows());
    }
    private static void handle(ServerPlayer p,CompoundTag t){
        var s=sessions.get(p);
        if(s==null || s.id!=t.getLong("session"))return;
        var be=s.ref.get();
        var net=be==null || be.isRemoved() || p.isSpectator() || be.getLevel()!=p.level()
                || !be.getBlockPos().closerToCenterThan(p.position(),8)?null:access(p,be);
        var link=s.link==null?null:s.link.get();
        if(net!=null && s.link!=null){
            var w=PipeWorld.get(p.serverLevel());w.rebuild(p.serverLevel());
            if(link==null || link.station()!=be || !PipePackets.linked(p,w.groups.get(link.pipe),link))net=null;
        }
        if(net==null){
            sessions.remove(p);
            var end=new CompoundTag();end.putLong("session",s.id);end.putBoolean("close",true);send(p,end);
            return;
        }
        int op=t.getInt("op"),side=t.getInt("side"),page=t.getInt("page");
        if(side<0 || side>=6)return;
        if(op==ROUTING){
            if(link!=null)PipePackets.open(p,link.pipe,link.side,true);
            return;
        }
        String note="";
        boolean full=op==VIEW;
        try{
            if(op==CATALOG){
                int tick=p.getServer().getTickCount();
                if(tick-catalogueTicks.getOrDefault(p,-100)>=10){
                    catalogueTicks.put(p,tick);
                    catalog(p,net,s.id);
                }
                return;
            }
            if(op!=POLL && op!=VIEW){
                if(!manager(p,net))throw new IllegalArgumentException("需要网络管理权限");
                if(be.revision!=t.getInt("rev")){
                    full=true;throw new IllegalArgumentException("设置已被其他人更改，请重新编辑");
                }
                if(op!=BIND && be.network!=net.getId())throw new IllegalArgumentException("请先绑定网络");
                switch(op){
                    case SAVE -> {
                        var tag=t.getCompound("face");
                        if(!fits(tag))throw new IllegalArgumentException("本页样品组件过大");
                        var edited=be.faces[side].edit(tag,p.registryAccess(),page);
                        for(var ch:edited.channels)ch.validate();
                        be.faces[side]=edited;
                        be.changed(side);full=true;note="已保存此面";
                        if(t.contains("next"))page=t.getInt("next");
                    }
                    case ARM -> {
                        be.armed=!be.armed;be.changed();full=true;note=be.armed?"已启用":"已暂停";
                    }
                    case BIND -> {
                        var current=DimensionsNet.getNetFromPlayer(p);
                        if(!manager(p,current))throw new IllegalArgumentException("需要目标网络管理权限");
                        be.bind(current);net=current;full=true;note="已绑定，确认配置后启用";
                    }
                    case COPY -> {
                        var clip=t.getBoolean("all")?be.templates(p.registryAccess()):be.faces[side].save(p.registryAccess());
                        clips.put(p,clip);note="配置已复制";
                    }
                    case PASTE -> {
                        var clip=clips.get(p);
                        if(clip==null)throw new IllegalArgumentException("请先复制");
                        paste(be,clip,side,t.getInt("turn"),p.registryAccess());
                        be.armed=false;be.changed();full=true;note="已粘贴，检查后启用";
                    }
                    case SUPPLY -> {
                        int i=t.getInt("index");
                        if(i<0 || i>=be.faces[side].out.length || be.faces[side].out[i]==null)return;
                        var item=new ItemStackKey(be.faces[side].out[i].item);
                        if(!Workshop.canSupply(p.serverLevel(),item))throw new IllegalArgumentException("无可用的工作台配方");
                        note=Workshop.stationSupply(net,p.getUUID(),item,t.getInt("amount"),t.getInt("low"));
                    }
                    default -> {return;}
                }
            }
        }catch(IllegalArgumentException ex){note=ex.getMessage();}
        var msg=view(p,be,net,s.id,side,full,page);
        if(note!=null && !note.isEmpty())msg.putString("note",note);
        send(p,msg);
    }
    static void paste(StationEntity be,CompoundTag clip,int side,int turn,net.minecraft.core.HolderLookup.Provider access){
        if(!clip.contains("templates")){be.faces[side]=Face.read(clip,access);return;}
        Face[] rotated=new Face[6];
        for(Direction d:StationEntity.SIDES){
            Direction dest=d;
            if(d.getAxis().isHorizontal())for(int i=0;i<Math.floorMod(turn,4);i++)dest=dest.getClockWise();
            var face=Face.read(clip.getList("templates",10).getCompound(d.ordinal()),access);
            if(face.signalInput!=0){
                var input=StationEntity.SIDES[face.signalInput-1];
                if(input.getAxis().isHorizontal())for(int i=0;i<Math.floorMod(turn,4);i++)input=input.getClockWise();
                face.signalInput=input.ordinal()+1;
            }
            rotated[dest.ordinal()]=face;
        }
        System.arraycopy(rotated,0,be.faces,0,6);
    }
    // Only when opening the picker. Group small packets to avoid per-tick net scans.
    private static void catalog(ServerPlayer p,DimensionsNet net,long id){
        var packet=new CompoundTag();packet.putLong("session",id);packet.putBoolean("reset",true);
        for(int type=1;type<=2;type++){
            ListTag page=new ListTag();
            int size=0;
            packet.putInt("catalog",type);
            Collection<?> rows=type==1?net.getUnifiedStorage().getStorage():NetKnowledgeStore.snapshot(net);
            for(var row:rows){
                net.minecraft.world.item.ItemStack item;
                if(row instanceof com.wintercogs.beyonddimensions.api.storage.key.KeyAmount pair && pair.amount()>0
                        && pair.key() instanceof ItemStackKey k)item=k.getReadOnlyStack();
                else if(row instanceof moze_intel.projecte.api.ItemInfo info)item=info.createStack();
                else continue;
                if(item.isEmpty())continue;
                var tag=item.copyWithCount(1).save(p.registryAccess());
                if(tag.sizeInBytes()>20000)continue;
                page.add(tag);size+=tag.sizeInBytes();
                if(size>=128000){
                    packet.put("items",page);send(p,packet.copy());
                    packet.remove("reset");page=new ListTag();size=0;
                }
            }
            packet.put("items",page);send(p,packet.copy());packet.remove("reset");
        }
    }
}
