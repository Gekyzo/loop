package io.github.gekyzo.loop;

import android.app.*;
import android.content.*;
import java.time.*;
import java.util.*;
import org.json.*;

public class Reminder extends BroadcastReceiver {
    static SharedPreferences prefs(Context c){
        return c.getSharedPreferences("loop",0);
    }
    static List<JSONObject> items(Context c){
        List<JSONObject> out=new ArrayList<>();
        for(Map.Entry<String,?> e:prefs(c).getAll().entrySet())
            if(e.getKey().startsWith("item-"))try{
                JSONObject item=new JSONObject((String)e.getValue());
                if(!item.optBoolean("deleted"))out.add(item);
            }catch(JSONException ignored){}
        return out;
    }
    static final String CHANNEL="reviews";
    static boolean enabled(Context c){
        NotificationManager n=c.getSystemService(NotificationManager.class);
        NotificationChannel channel=n.getNotificationChannel(CHANNEL);
        return n.areNotificationsEnabled() && (channel==null||channel.getImportance()!=0);
    }
    @Override public void onReceive(Context c,Intent intent){sync(c);}
    static void sync(Context c){
        NotificationManager n=c.getSystemService(NotificationManager.class);
        n.createNotificationChannel(new NotificationChannel(CHANNEL,"Daily review",NotificationManager.IMPORTANCE_DEFAULT));
        AlarmManager alarms=c.getSystemService(AlarmManager.class);
        PendingIntent alarm=PendingIntent.getBroadcast(c,0,new Intent(c,Reminder.class),PendingIntent.FLAG_IMMUTABLE);
        alarms.cancel(alarm);
        if(!enabled(c))return;
        LocalDateTime now=LocalDateTime.now(), first=LocalDateTime.MAX;
        LocalDate today=now.toLocalDate();
        int due=0;
        for(JSONObject x:items(c))if(!x.optBoolean("done")){
            LocalDateTime t=LocalDateTime.parse(x.optString("due"));
            if(t.isBefore(first))first=t;
            if(!t.isAfter(now))due++;
        }
        if(due==0)n.cancel(1);
        if(first.equals(LocalDateTime.MAX))return;
        LocalDate sent=LocalDate.parse(prefs(c).getString("sent","1970-01-01"));
        if(due>0&&!sent.equals(today)){
            PendingIntent open=PendingIntent.getActivity(c,1,new Intent(c,Main.class)
                .setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),PendingIntent.FLAG_IMMUTABLE);
            Notification summary=new Notification.Builder(c,CHANNEL).setSmallIcon(R.drawable.notice)
                .setContentTitle("Time for your Loop review")
                .setContentText(due+(due==1?" saved item is":" saved items are")+" ready to review")
                .setContentIntent(open).setAutoCancel(true).build();
            try{n.notify(1,summary);}catch(SecurityException denied){return;}
            prefs(c).edit().putString("sent",today.toString()).apply();
            sent=today;
        }
        LocalDateTime next=Logic.next(now,sent,first);
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,
            next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),alarm);
    }
}
