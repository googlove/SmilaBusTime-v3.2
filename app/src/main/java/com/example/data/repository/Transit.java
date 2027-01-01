package com.example.data.repository;

import java.time.LocalDate;
import java.util.*;

/** Pure engine. All times are minutes from local service-day midnight. */
public final class Transit {
    private static final java.util.regex.Pattern SPACE=java.util.regex.Pattern.compile("\\s+");
    private static final java.util.regex.Pattern PREFIX=java.util.regex.Pattern.compile("^(вул\\.|вулиця|зуп\\.)\\s*");
    public static String key(String raw) {
        String s=SPACE.matcher(raw.toLowerCase(Locale.ROOT).trim()).replaceAll(" ");
        s=PREFIX.matcher(s).replaceFirst("").replace("№ ","№");
        switch(s) {
            case "ст. шевченка": return "ст. т. шевченка";
            default:return s;
        }
    }
    public static int minute(String raw) {
        String t=raw.split("\\(",2)[0].trim();
        if(!t.matches("[0-9]{1,2}:[0-5][0-9]")) return -1;
        int h=Integer.parseInt(t.substring(0,t.indexOf(':')));
        return h>23?-1:h*60+Integer.parseInt(t.substring(t.length()-2));
    }
    public static boolean runs(String rule,String raw,LocalDate date) {
        int d=date.getDayOfWeek().getValue(), m=minute(raw);
        if(m<0) return false;
        String w=rule.toLowerCase(Locale.ROOT).trim(), t=raw.toLowerCase(Locale.ROOT);
        if(w.startsWith("вт, ср, чт")) {
            if(d<2 || d>6 || (d==6 && m>680)) return false;
        } else if(w.contains("вт, ср, пт, сб")) {
            if(d!=2 && d!=3 && d!=5 && d!=6) return false;
        } else if(w.equals("вт,чт,сб,нд")) {
            if(d!=2 && d!=4 && d<6) return false;
        } else if(w.startsWith("щоденно")) {
            if(w.contains("крім пн") && d==1 || w.contains("крім неділі") && d==7) return false;
            if(w.contains("суботу до 13") && d==6 && m>780) return false;
            if(w.contains("11:35") && d>=6 && m>695) return false;
        } else if(w.contains("буд") || w.equals("пн-пт")) {
            if(d>5) return false;
        } else if(w.contains("вихідні")) {
            if(d<6) return false;
        } else if(w.equals("пн-сб")) {
            if(d==7) return false;
        } else if(!w.isEmpty()) return false;
        if(t.contains("вт,сб")) return d==2||d==6;
        if(t.contains("пн-пт")||t.contains("будн")) return d<=5;
        if(t.contains("пн-сб")) return d<=6;
        if(t.contains("сб-нд")) return d>=6;
        return !t.contains("(сб)")||d==6;
    }
    public static final class Leg {
        public final String bus,dir,from,to;
        public final int start,end;
        private final String fromKey,toKey;
        Leg(String b,String n,String f,String t,int s,int e){
            bus=b;dir=n;from=f;to=t;start=s;end=e;fromKey=key(f);toKey=key(t);
        }
    }
    private static final class Line {
        String bus,dir;
        String[] names,keys;
        int[] offsets,times;
    }
    private final List<Line> lines=new ArrayList<>();
    public void add(String bus,String dir,String[] names,int[] offsets,int[] times) {
        Line l=new Line();
        l.bus=bus;l.dir=dir;l.names=names;l.offsets=offsets;l.times=times;
        l.keys=new String[names.length];
        for(int i=0;i<names.length;i++) l.keys[i]=key(names[i]);
        lines.add(l);
    }
    // Round-based earliest arrival search. An additional boarding costs at least 5 min.
    public List<List<Leg>> search(String a,String b,int after,int before,int changes,boolean latest){
        return search(a,b,after,before,changes,latest,5);
    }
    public List<List<Leg>> search(String a,String b,int after,int before,int changes,boolean latest,int minimum){
        if(minimum<5)throw new IllegalArgumentException("Minimum transfer is five minutes");
        String src=key(a),dst=key(b);
        List<List<Leg>> answers=new ArrayList<>();
        if(src.equals(dst)||src.isEmpty()||dst.isEmpty())return answers;
        Map<String,List<Leg>> prev=new HashMap<>();
        prev.put(latest?dst:src,new ArrayList<>());
        for(int round=0;round<=changes;round++){
            Map<String,List<Leg>> next=new HashMap<>();
            for(Line l:lines) for(int i=0;i<l.keys.length;i++){
                List<Leg> path=prev.get(l.keys[i]);
                if(round>0){
                    path=null;
                    for(List<Leg> candidate:prev.values()){
                        Leg prevLeg=candidate.get(latest?0:candidate.size()-1);
                        if(!(latest?prevLeg.fromKey:prevLeg.toKey).equals(l.keys[i]) || prevLeg.bus.equals(l.bus))continue;
                        if(path==null || (latest?prevLeg.start>path.get(0).start:prevLeg.end<path.get(path.size()-1).end))path=candidate;
                    }
                }
                if(path==null)continue;
                int limit=latest?before:after;
                if(round>0){
                    Leg near=path.get(latest?0:path.size()-1);
                    if(near.bus.equals(l.bus))continue;
                    limit=latest?near.start-minimum:near.end+minimum;
                }
                for(int base:l.times){
                    int here=base+l.offsets[i];
                    if(latest?here>limit:here<limit)continue;
                    for(int j=i+(latest?-1:1);j>=0 && j<l.keys.length;j+=latest?-1:1){
                        int f=Math.min(i,j),t=Math.max(i,j);
                        int s=base+l.offsets[f],e=base+l.offsets[t];
                        if(s<after||e>before||e<=s)continue;
                        String k=l.keys[j];
                        boolean goal=k.equals(latest?src:dst);
                        if(k.equals(latest?dst:src))continue;
                        boolean repeats=false;
                        for(Leg leg:path)if((latest?leg.toKey:leg.fromKey).equals(k))repeats=true;
                        if(repeats)continue;
                        String slot=k+"|"+l.bus;
                        List<Leg> old=next.get(slot);
                        if(!goal && old!=null && (latest?old.get(0).start>=s:old.get(old.size()-1).end<=e))continue;
                        List<Leg> p=new ArrayList<>(path);
                        p.add(latest?0:p.size(),new Leg(l.bus,l.dir,l.names[f],l.names[t],s,e));
                        if(goal)answers.add(p);else next.put(slot,p);
                    }
                }
            }
            prev=next;
        }
        answers.sort((x,y)->latest?Integer.compare(y.get(0).start,x.get(0).start):
          Integer.compare(x.get(x.size()-1).end,y.get(y.size()-1).end));
        return answers;
    }
}
