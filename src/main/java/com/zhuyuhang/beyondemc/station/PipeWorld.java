package com.zhuyuhang.beyondemc.station;

import java.util.*;
import net.minecraft.core.*;
import net.minecraft.nbt.*;
import net.minecraft.server.level.*;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import com.wintercogs.beyonddimensions.api.dimensionnet.DimensionsNet;
import static com.zhuyuhang.beyondemc.station.PipeEntity.Port;

/** Persistent line identity and ACL, with a loaded-only graph per dimension. */
final class PipeWorld extends SavedData {
    static final class Line {
        final UUID id,owner;
        final Set<UUID> friends=new HashSet<>();
        final int[] rates=new int[4];
        int route;
        boolean lights=true;
        Line(UUID id,UUID owner){this.id=id;this.owner=owner;}
        boolean allows(UUID who){return owner.equals(who)||friends.contains(who);}
    }
    final Map<UUID,Line> lines=new HashMap<>();
    final Map<BlockPos,PipeEntity> nodes=new HashMap<>();
    final Map<PipeEntity,Group> groups=new HashMap<>();
    final List<Group> loaded=new ArrayList<>();
    final Set<net.minecraft.world.level.ChunkPos> waiting=new HashSet<>();
    boolean dirty=true;
    long revision;
    static PipeWorld get(ServerLevel l){
        return l.getDataStorage().computeIfAbsent(new Factory<>(PipeWorld::new,PipeWorld::read),"beyondemc_pipes");
    }
    static PipeWorld read(CompoundTag t,HolderLookup.Provider a){
        var w=new PipeWorld();
        for(var v:t.getList("lines",10)){
            var r=(CompoundTag)v;
            var line=new Line(r.getUUID("id"),r.getUUID("owner"));w.lines.put(line.id,line);
            for(var f:r.getList("friends",11))line.friends.add(NbtUtils.loadUUID(f));
            line.route=r.getInt("route");line.lights=r.getBoolean("lights");
            if(r.getIntArray("rates").length==4)System.arraycopy(r.getIntArray("rates"),0,line.rates,0,4);
        }
        return w;
    }
    @Override public CompoundTag save(CompoundTag t,HolderLookup.Provider a){
        var list=new ListTag();
        for(var l:lines.values()){
            var r=new CompoundTag();list.add(r);
            r.putUUID("id",l.id);r.putUUID("owner",l.owner);
            var friends=new ListTag();for(var id:l.friends)friends.add(NbtUtils.createUUID(id));
            r.put("friends",friends);r.putIntArray("rates",l.rates);
            r.putInt("route",l.route);r.putBoolean("lights",l.lights);
        }
        t.put("lines",list);return t;
    }
    static boolean admin(UUID who,int id){
        var net=id<0?null:DimensionsNet.getNetFromId(id);
        return who!=null && net!=null && (net.isOwner(who)||net.isManager(who));
    }
    static class Group {
        final Line line;
        final List<PipeEntity> pipes=new ArrayList<>();
        final List<Port> ends=new ArrayList<>();
        final Set<Integer> networks=new HashSet<>();
        final PipeFlow flow=new PipeFlow();
        Group(Line line){this.line=line;}
        Port end(PipeEntity pipe,Direction arm){
            var port=arm==null?null:pipe.ports.get(arm);
            return port!=null && ends.contains(port)?port:null;
        }
        boolean permits(UUID who){return line.allows(who) && networks.stream().allMatch(id->admin(who,id));}
        boolean safe(){
            for(var p:ends)if(!p.paused && p.active()){
                if(p.seen!=null && p.seen.isRemoved())return false;
                if(p.station()!=null && (p.station().network!=p.net || p.net<0))return false;
                if(!networks.isEmpty() && networks.stream().anyMatch(n->!admin(p.editor,n)))return false;
            }
            return true;
        }
    }
    void place(ServerLevel l,PipeEntity e,UUID who){
        e.graph=this;nodes.put(e.getBlockPos(),e);
        rebuild(l);
        for(var d:StationEntity.SIDES){
            var other=nodes.get(e.getBlockPos().relative(d));
            var g=groups.get(other);
            if(g==null || !g.permits(who) || other.cut(d.getOpposite()))continue;
            if(e.line==null)e.line=g.line.id;
            else if(!e.line.equals(g.line.id))e.cuts|=1<<d.ordinal();
        }
        if(e.line==null){
            e.line=UUID.randomUUID();lines.put(e.line,new Line(e.line,who));setDirty();
        }
        e.changed();
        for(var d:StationEntity.SIDES){
            var pos=e.getBlockPos().relative(d);
            if(!e.cut(d) && l.hasChunkAt(pos) && l.getBlockEntity(pos) instanceof StationEntity)
                connectNew(l,e,d,who);
        }
    }
    // Placement is the authorization event. A graph rebuild, chunk load, click
    // or replacement must never grant a pre-existing pipe access to a station.
    void connectNew(ServerLevel level,PipeEntity pipe,Direction arm,UUID who){
        if(pipe.cut(arm))return;
        var previous=pipe.ports.get(arm);
        if(previous!=null && (previous.editor!=null || previous.active() || previous.paused || !previous.pending.isEmpty()))return;
        dirty=true;rebuild(level);
        var g=groups.get(pipe);
        var port=g==null?null:g.end(pipe,arm);
        if(port==null || port.station()==null || !g.permits(who) || !admin(who,port.station().network))return;
        port.confirm(who,true,port.device);
    }
    static String device(ServerLevel l,BlockPos pos){
        return BuiltInRegistries.BLOCK.getKey(l.getBlockState(pos).getBlock()).toString();
    }
    void rebuild(ServerLevel l){
        if(!dirty)return;
        dirty=false;waiting.clear();revision++;loaded.clear();groups.clear();
        for(var node:nodes.values()){
            var line=lines.get(node.line);
            if(line==null || groups.containsKey(node) || node.isRemoved())continue;
            var g=new Group(line);loaded.add(g);g.pipes.add(node);groups.put(node,g);
            for(int i=0;i<g.pipes.size();i++){
                var pipe=g.pipes.get(i);
                int arms=0,sockets=0;
                for(var d:StationEntity.SIDES){
                    if(pipe.cut(d))continue;
                    var pos=pipe.getBlockPos().relative(d);
                    var next=nodes.get(pos);
                    if(next!=null){
                        var old=pipe.ports.get(d);
                        if(old!=null)old.pause();
                        if(line.id.equals(next.line) && !next.cut(d.getOpposite()) && !next.isRemoved()){
                            arms|=1<<d.ordinal();
                            if(groups.putIfAbsent(next,g)==null)g.pipes.add(next);
                        }
                        continue;
                    }
                    var p=pipe.ports.get(d);
                    if(!l.hasChunkAt(pos)){
                        waiting.add(new net.minecraft.world.level.ChunkPos(pos));
                        if(p!=null)p.seen=null;
                        continue;
                    }
                    var be=l.getBlockEntity(pos);
                    if(!(be instanceof StationEntity) && !PipeFlow.capable(l,pos,d.getOpposite())){
                        if(p!=null)p.pause();
                        continue;
                    }
                    if(be instanceof PipeEntity)continue;
                    if(p==null){p=new Port(pipe,d);pipe.ports.put(d,p);}
                    String device=device(l,pos);
                    int id=be instanceof StationEntity station?station.network:-1;
                    if(!device.equals(p.device) || id!=p.net || p.seen!=null && p.seen!=be)p.pause();
                    p.seen=be;
                    if(!p.active()){p.device=device;p.net=id;}
                    arms|=1<<d.ordinal();sockets|=1<<d.ordinal();g.ends.add(p);
                    if(!p.paused && p.active() && id>=0)g.networks.add(id);
                }
                if(pipe.flow!=0){pipe.flow=pipe.lastMask=0;pipe.sync();}
                pipe.visuals(arms,sockets);
            }
            g.ends.sort(Comparator.comparing((Port p)->p.pos).thenComparing(p->p.side));
        }
    }
    static void tick(LevelTickEvent.Post event){
        if(!(event.getLevel() instanceof ServerLevel l))return;
        var w=get(l);
        if(w.nodes.isEmpty() && w.loaded.isEmpty())return;
        if(!w.dirty && l.getGameTime()%10==0)
            for(var chunk:w.waiting)if(l.hasChunk(chunk.x,chunk.z)){w.dirty=true;break;}
        w.rebuild(l);
        for(var g:w.loaded){
            if(w.dirty)break;
            g.flow.run(l,g);
        }
    }
}
