package dev.jeremiah.zik2;
import java.io.IOException;
import java.util.*;
public final class SoundstageStageTest {
 static class Spy implements Headset.Link {
   final List<String> log=new ArrayList<>(); final DemoLink demo=new DemoLink();
   public Map<String,String> get(String path,String tag)throws IOException {log.add(path);return demo.get(path,tag);}
   public void set(String path,String value)throws IOException {log.add(path+"="+value);demo.set(path,value);}
 }
 public static void main(String[] args)throws Exception {
   Spy spy=new Spy(); Headset model=new Headset(spy); Map<String,String> result=Soundstage.apply(model,"jazz","120",true);
   if(!Soundstage.recognized(result)||!"jazz".equals(result.get("concert_room"))||!"120".equals(result.get("concert_angle"))||!"true".equals(result.get("concert_enabled")))throw new AssertionError(result);
   if(!spy.log.contains("/api/audio/sound_effect/angle/set=120"))throw new AssertionError(spy.log);
   spy.log.clear();Soundstage.apply(model,"jazz","120",true);
   for(String action:spy.log)if(action.contains("/set="))throw new AssertionError("unnecessary write "+action);
   System.out.println("Soundstage room/angle/enable independently confirmed, repeated apply sends no writes");
 }
}
