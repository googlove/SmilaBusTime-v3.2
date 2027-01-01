import java.time.*;
import java.io.*;
import java.util.*;
import com.example.data.repository.Transit;
class Check {
 public static void main(String[] args)throws Exception{
  LocalDate monday=LocalDate.of(2026,12,28);
  Set<String> ids=new TreeSet<>();
  int events=0;
  for(int i=0;i<7;i++){
   LocalDate date=monday.plusDays(i);
   Transit engine=new Transit();
   Set<String> seen=new HashSet<>();
   try(BufferedReader r=new BufferedReader(new InputStreamReader(new FileInputStream(args[0]),"UTF-8"))){
    String line;
    while((line=r.readLine())!=null){
     String[] f=line.split("\t");
     List<Integer> departures=new ArrayList<>();
     for(String t:f[3].split(";")){
      assert Transit.minute(t)>=0:t;
      if(!Transit.runs(f[2],t,date))continue;
      events++;
      ids.add(f[0]);
      seen.add(f[0]+":"+Transit.minute(t));
      departures.add(Transit.minute(t));
     }
     if(f.length>4)engine.add(f[0],f[1],f[4].split(";"),Arrays.stream(f[5].split(";")).mapToInt(Integer::parseInt).toArray(),departures.stream().mapToInt(Integer::intValue).toArray());
    }
   }
   assert seen.contains("129:650")==(i<5);
   assert seen.contains("129:710")==(i>=5);
   assert seen.contains("129:830")==(i<5);
   assert seen.contains("309:315")==Set.of(1,2,4,5).contains(i);
   assert seen.contains("126:350")==Set.of(1,3,5,6).contains(i);
   assert seen.contains("48:425")==(i==1||i==5);
   assert seen.contains("140:320")==(i<5);
   assert seen.contains("155:660")==(i==5);
   assert !engine.search("Центр","АС-1",0,1440,0,false).isEmpty();
   assert !engine.search("Центр","Вокзал",0,960,2,true).isEmpty();
   assert engine.search("АС-1","Центр",1439,1440,2,false).isEmpty();
   assert engine.search("АС-1","Центр",0,1440,0,false).get(0).get(0).end>0;
  }
  assert ids.size()==28:ids;
  assert !Transit.key("ТЦентр").equals(Transit.key("ЦЕНТР"));
  assert !Transit.key("Вокзал").equals(Transit.key("Ст. Т. Шевченка"));
  assert !Transit.key("Лікарня").equals(Transit.key("Райлікарня"));
  Transit e=new Transit();
  for(int i=0;i<3;i++) e.add(""+i,"test",new String[]{"s"+i,"s"+(i+1)},new int[]{0,10},new int[]{60+i*15});
  assert e.search("s0","s3",0,100,2,true).size()==1;
  assert e.search("s0","s3",0,99,2,false).isEmpty();
  assert e.search("s0","s3",0,100,1,false).isEmpty();
  for(boolean latest:new boolean[]{true,false}){
   assert e.search("s0","s3",0,100,2,latest,5).size()==1;
   assert e.search("s0","s3",0,100,2,latest,10).isEmpty();
   assert e.search("s0","s2",0,100,0,latest,5).isEmpty();
  }
  System.out.println(ids.size()+" routes / 7 days, "+events+" departures OK");
 }
}
