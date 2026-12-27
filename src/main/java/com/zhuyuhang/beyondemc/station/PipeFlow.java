package com.zhuyuhang.beyondemc.station;

import java.util.*;
import net.minecraft.core.*;
import net.minecraft.server.level.*;

import com.zhuyuhang.beyondemc.config.BeyondEmcConfig;
import net.neoforged.neoforge.capabilities.Capabilities;
import static com.zhuyuhang.beyondemc.station.PipeEntity.Port;

/** One scheduler per connected component. No block tickers or travelling stacks. */
final class PipeFlow {
    private final int[] first=new int[4],turn=new int[4],sleep=new int[4],resume=new int[4];
    private final Map<PipeEntity,Map<PipeEntity,PipeEntity>> paths=new LinkedHashMap<>();
    // A short, independent trail for each direction also shows alternating
    // deliveries when the whole line is limited to one operation at a time.
    private final Map<PipeEntity,long[]> lit=new HashMap<>();
    static boolean capable(ServerLevel l,BlockPos pos,Direction face){
        return l.getCapability(Capabilities.ItemHandler.BLOCK,pos,face)!=null ||
            l.getCapability(Capabilities.FluidHandler.BLOCK,pos,face)!=null ||
            l.getCapability(Capabilities.EnergyStorage.BLOCK,pos,face)!=null ||
            ResourceChannel.MEK && ChemicalPort.neighbor(l,pos,face)!=null;
    }
    private Map<PipeEntity,PipeEntity> tree(PipeEntity start){
        if(paths.size()>=32 && !paths.containsKey(start))paths.clear();
        return paths.computeIfAbsent(start,root->{
            var prev=new HashMap<PipeEntity,PipeEntity>();
            var queue=new ArrayDeque<PipeEntity>();queue.add(root);prev.put(root,root);
            while(!queue.isEmpty()){
                var cur=queue.remove();
                for(var d:StationEntity.SIDES){
                    if(cur.cut(d))continue;
                    var next=root.graph.nodes.get(cur.getBlockPos().relative(d));
                    if(next!=null && root.line.equals(next.line) && !next.cut(d.getOpposite())
                            && prev.putIfAbsent(next,cur)==null)queue.add(next);
                }
            }
            return prev;
        });
    }
    int distance(Port from,Port to){
        var map=tree(from.pipe);int n=0;
        for(var p=to.pipe;p!=from.pipe;p=map.get(p)){if(p==null)return Integer.MAX_VALUE;n++;}
        return n;
    }
    void light(Port a,Port b,long time){
        var prev=tree(a.pipe);
        Direction exit=b.side;
        for(var p=b.pipe;p!=null;p=prev.get(p)){
            var parent=prev.get(p);
            var pos=p.getBlockPos();
            var delta=parent.getBlockPos().subtract(pos);
            Direction entry=p==a.pipe?a.side:Direction.fromDelta(delta.getX(),delta.getY(),delta.getZ());
            var until=lit.computeIfAbsent(p,ignored->new long[12]);
            until[entry.ordinal()]=until[6+exit.ordinal()]=time+5;
            if(p==a.pipe)break;
            exit=entry.getOpposite();
        }
    }
    void run(ServerLevel l,PipeWorld.Group g){
        long now=l.getGameTime();
        transfer(l,g,now);
        lit.entrySet().removeIf(row->{
            var pipe=row.getKey();
            var until=row.getValue();
            int mask=0;
            if(g.line.lights)for(var d:StationEntity.SIDES){
                if(until[d.ordinal()]>now)mask|=PipeEntity.inward(d);
                if(until[6+d.ordinal()]>now)mask|=PipeEntity.outward(d);
            }
            if(pipe.flow!=mask){pipe.flow=mask;pipe.sync();}
            return mask==0;
        });
    }
    private void transfer(ServerLevel l,PipeWorld.Group g,long now){
        if(g.ends.isEmpty())return;
        for(var p:g.ends){
            if(!p.active() && p.pending.isEmpty())continue;
            if(now%20==0){
                System.arraycopy(p.sent,0,p.lastOut,0,4);System.arraycopy(p.received,0,p.lastIn,0,4);
                Arrays.fill(p.sent,0);Arrays.fill(p.received,0);
            }
            if(p.paused)continue;
            if(!l.hasChunkAt(p.pos)){p.pipe.graph.dirty=true;return;}
            if(l.getBlockEntity(p.pos)!=p.seen || p.station()!=null && p.station().network!=p.net){p.pause();return;}
            if(p.shared)continue; // station owns its redstone input and pulse budget
            boolean signal=false;
            for(var c:p.config)if(c.mode!=0 && c.signal!=0){signal=l.hasNeighborSignal(p.pipe.getBlockPos());break;}
            if(signal!=p.powered){
                if(signal)for(var c:p.config)if(c.signal==3){
                    p.pulse[c.kind]=(c.mode&1)!=0?c.rate:0;
                    p.pulseIn[c.kind]=(c.mode&2)!=0?c.rate:0;
                }
                p.powered=signal;p.pipe.setChanged();Arrays.fill(sleep,0);
            }
            if(!p.pending.isEmpty() && now%5==0)new PipeAccess(l,p,p.pendingKind,PipeConfig.MAX).retry();
        }
        if(g.ends.size()<2 || !g.safe())return;
        for(int k=0;k<(ResourceChannel.MEK?4:3);k++){
            if(sleep[k]>0){sleep[k]--;continue;}
            if(!schedule(l,g,k))sleep[k]=4;
        }
    }
    static void debit(PipeAccess a,int n,boolean source){
        var p=a.port;int k=a.kind;
        if(source){a.remainingOut-=n;p.sent[k]+=n;}
        else{a.remainingIn-=n;p.received[k]+=n;}
        if(!p.shared && a.config.signal==3){
            if(source)p.pulse[k]-=n;else p.pulseIn[k]-=n;
            p.pipe.setChanged();
        }
    }
    private boolean schedule(ServerLevel l,PipeWorld.Group g,int k){
        var sources=new ArrayList<PipeAccess>();var targets=new ArrayList<PipeAccess>();
        int cap=BeyondEmcConfig.pipeMaximum();
        int fastest=0;
        for(var p:g.ends){
            var c=p.config[k];
            int mode=p.mode(k);
            if(mode==0 || p.paused)continue;
            if(!p.shared && (c.signal==1 && !p.powered || c.signal==2 && p.powered
                    || c.signal==3 && p.pulse[k]<=0 && p.pulseIn[k]<=0))continue;
            var a=new PipeAccess(l,p,k,cap);
            if(a.slots==0)continue;
            if((mode&1)!=0 && a.remainingOut>0 && p.pending.isEmpty()){sources.add(a);fastest=Math.max(fastest,a.rate);}
            if((mode&2)!=0 && a.remainingIn>0)targets.add(a);
        }
        if(sources.isEmpty() || targets.isEmpty())return false;
        int limit=Math.min(cap,g.line.rates[k]>0?g.line.rates[k]:(int)Math.min(PipeConfig.MAX,8L*fastest));
        int initial=limit;
        // Finish a truncated scan before starting another priority round.
        // Otherwise empty duplex inventories can spend the entire work budget
        // every tick before a station even gets to offer its output.
        int start=resume[k]%sources.size();
        resume[k]=0;
        Collections.rotate(sources,-Math.floorMod(first[k],sources.size()));
        sources.sort(Comparator.comparingInt((PipeAccess a)->-a.config.priority).thenComparing(a->a.station!=null));
        int operations=BeyondEmcConfig.pipeOperations();
        for(int index=0;index<sources.size();index++){
            int current=(start+index)%sources.size();
            if(operations<2){resume[k]=current;break;}
            var a=sources.get(current);
            var p=a.port;
            var list=new ArrayList<PipeAccess>();
            for(var b:targets)if(!p.pos.equals(b.port.pos) && a.config.color==b.config.color &&
                    (!a.follows() || b.whitelist()) &&
                    (a.station==null || b.station==null || a.station.network!=b.station.network))list.add(b);
            if(list.isEmpty())continue;
            // Build the source cursor in stable port order before rotating receivers.
            int slots=a.sourceSlots(list);
            if(slots==0)continue;
            if(g.line.route==0)Collections.rotate(list,-Math.floorMod(turn[k],list.size()));
            if(g.line.route==1)list.sort(Comparator.comparingInt(b->distance(p,b.port)));
            list.sort(Comparator.comparingInt(b->-b.config.priority));
            Set<Port> shown=null;
            int misses=0;
            while(a.remainingOut>0 && misses<slots && limit>0){
                if(operations<2 || p.pipe.graph.dirty || !p.pending.isEmpty())break;
                operations--;
                int slot=Math.floorMod(p.cursor[k]++,slots);
                int next=p.nextTarget[k]%list.size();
                p.nextTarget[k]=0;
                misses++;
                var row=a.outgoing(slot);
                if(row==null || row.amount()<=0)continue;
                var key=row.key();var source=a.rule(0,key);
                if(source==null)continue;
                int want=Math.min(limit,a.remainingOut);
                if(source.keep>0 && !(a.station!=null && k==0)){
                    long count=a.stock(source,key);
                    if(count<=source.keep)continue;
                    want=(int)Math.min(want,count-source.keep);
                }
                for(int j=next;j<list.size();j++){
                    if(operations==0){
                        // Re-read the source and revalidate the remaining targets
                        // on the next pass. No stack or capability is cached.
                        p.cursor[k]--;p.nextTarget[k]=j;
                        break;
                    }
                    var b=list.get(j);
                    operations--;
                    if(b.remainingIn<=0)continue;
                    var dest=b.rule(1,key);
                    if(dest==null)continue;
                    int n=Math.min(want,b.remainingIn);
                    if(g.line.route==0 && list.size()>1)n=Math.min(n,Math.max(1,(int)(((long)a.rate+list.size()-1)/list.size())));
                    long count=0;
                    if(dest.target>0){
                        count=b.stock(dest,key);
                        if(count<0)continue;
                        if(count>=dest.target){latch(b,dest,false);continue;}
                        if(!dest.filling && count>=(dest.low==0?dest.target:dest.low))continue;
                        latch(b,dest,true);n=(int)Math.min(n,dest.target-count);
                    }
                    int moved=a.send(slot,row,b,n,source.keep);
                    if(moved<=0){if(!p.pending.isEmpty() || p.pipe.graph.dirty)break;continue;}
                    if(a.station==null)a.change(key,-moved);
                    if(b.station==null){b.change(key,moved);b.delivered(key);}
                    limit-=moved;debit(a,moved,true);debit(b,moved,false);
                    if(dest.target>0 && count+moved>=dest.target)latch(b,dest,false);
                    misses=0;
                    if(g.line.lights && !p.pipe.graph.dirty){
                        if(shown==null)shown=new HashSet<>();
                        if(shown.add(b.port))light(p,b.port,l.getGameTime());
                    }
                    if(g.line.route==0){
                        turn[k]++;
                        if(list.size()>1){
                            int end=j+1;
                            while(end<list.size() && list.get(end).config.priority==b.config.priority)end++;
                            list.remove(j);list.add(end-1,b);
                        }
                    }
                    break;
                }
            }
            if(limit==0 || p.pipe.graph.dirty)break;
        }
        if(resume[k]==0)first[k]++;
        return limit<initial;
    }
    void latch(PipeAccess b,PipeConfig.Entry e,boolean on){
        if(e.filling!=on){e.filling=on;b.port.pipe.setChanged();}
    }
}
