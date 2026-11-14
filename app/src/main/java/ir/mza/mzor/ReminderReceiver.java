package ir.mza.mzor;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.media.RingtoneManager;
import android.os.Build;

import androidx.core.app.NotificationCompat;

public class ReminderReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        String title = intent.getStringExtra("title");
        if (title == null || title.isEmpty()) title = "یادآوری دفتر";
        String id = intent.getStringExtra("id");
        String repeat = intent.getStringExtra("repeat");

        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        String channel = "mza_reminders";
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(channel, "یادآوری دفتر", NotificationManager.IMPORTANCE_HIGH);
            ch.setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION), null);
            nm.createNotificationChannel(ch);
        }
        Intent open = new Intent(context, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(context, 0, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        NotificationCompat.Builder b = new NotificationCompat.Builder(context, channel)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("مزور")
                .setContentText(title)
                .setAutoCancel(true)
                .setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION))
                .setContentIntent(pi)
                .setPriority(NotificationCompat.PRIORITY_HIGH);
        nm.notify(id == null ? 1 : Math.abs(id.hashCode()), b.build());

        if ("daily".equals(repeat) || "weekly".equals(repeat)) {
            long next = System.currentTimeMillis() + ("weekly".equals(repeat) ? 7L : 1L) * 24L * 60L * 60L * 1000L;
            Intent again = new Intent(context, ReminderReceiver.class);
            again.putExtra("title", title);
            again.putExtra("id", id);
            again.putExtra("repeat", repeat);
            PendingIntent npi = PendingIntent.getBroadcast(context, id == null ? 1 : Math.abs(id.hashCode()), again, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            android.app.AlarmManager am = (android.app.AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
            if (am != null) {
                if (Build.VERSION.SDK_INT >= 23) am.setExactAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, next, npi);
                else am.setExact(android.app.AlarmManager.RTC_WAKEUP, next, npi);
            }
        }
    }
}
