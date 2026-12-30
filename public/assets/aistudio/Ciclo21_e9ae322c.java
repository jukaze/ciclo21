package br.com.ciclo21;

import android.Manifest;
import android.app.Activity;
import android.app.AlarmManager;
import android.app.Application;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.app.backup.BackupAgentHelper;
import android.app.backup.BackupManager;
import android.app.backup.FileBackupHelper;
import android.app.backup.SharedPreferencesBackupHelper;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

public class Ciclo21 extends Application {
    public static final String CHANNEL_ALARM_ID = "ciclo21_alarm_channel";
    
        @Override
        public void onCreate() {
            super.onCreate();
            createNotificationChannels();
            AlarmScheduler.scheduleNextAlarm(this);
        }
    
        private void createNotificationChannels() {
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm == null) return;
    
            NotificationChannel alarmChannel = new NotificationChannel(
                    CHANNEL_ALARM_ID,
                    "Alarme Ciclo21",
                    NotificationManager.IMPORTANCE_HIGH
            );
            alarmChannel.setDescription("Alarme diário do anticoncepcional Ciclo 21");
            alarmChannel.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
            alarmChannel.setBypassDnd(true);
            alarmChannel.enableVibration(false); // Vibrator gerenciado pelo AlarmForegroundService
            alarmChannel.setSound(null, null);   // Áudio gerenciado via USAGE_ALARM no MediaPlayer
            nm.createNotificationChannel(alarmChannel);
        }

    public static class PillLogEntry {
        public static final String STATUS_TAKEN = "TAKEN";
        public static final String STATUS_FORGOTTEN = "FORGOTTEN";
        public static final String STATUS_PAUSE = "PAUSE";

        public String date;         // YYYY-MM-DD
        public String status;       // TAKEN, FORGOTTEN, PAUSE
        public String expectedTime; // HH:mm
        public String takenTime;    // HH:mm or ""
        public int delayMinutes;    // >= 0

        public PillLogEntry() {
            this.date = "";
            this.status = STATUS_TAKEN;
            this.expectedTime = "21:00";
            this.takenTime = "";
            this.delayMinutes = 0;
        }

        public PillLogEntry(String date, String status, String expectedTime, String takenTime, int delayMinutes) {
            this.date = date;
            this.status = status;
            this.expectedTime = expectedTime;
            this.takenTime = takenTime;
            this.delayMinutes = Math.max(0, delayMinutes);
        }
    }
    public static class CicloConfig {
        public boolean setupCompleted = false;
        public boolean continuousMode = false; // false = 21+7 com pausas, true = contínuo
        public String startDate = "";          // YYYY-MM-DD
        public String pauseWeekStartDate = ""; // YYYY-MM-DD (início da semana de pausa)
        public String usualTime = "21:00";     // HH:mm
        public String todayOverrideTime = "";  // HH:mm (quando atrasada no dia do setup)
        public String todayOverrideDate = "";  // YYYY-MM-DD
        public int snoozeCount = 0;
        public long snoozeUntilMillis = 0L;
        public boolean darkTheme = true;       // Monokai Pro Dark (default) or Light
        public List<PillLogEntry> history = new ArrayList<>();

        public PillLogEntry findEntryForDate(String dateStr) {
            if (dateStr == null) return null;
            for (PillLogEntry e : history) {
                if (dateStr.equals(e.date)) {
                    return e;
                }
            }
            return null;
        }

        public void upsertEntry(PillLogEntry entry) {
            if (entry == null || entry.date == null || entry.date.isEmpty()) return;
            for (int i = 0; i < history.size(); i++) {
                if (entry.date.equals(history.get(i).date)) {
                    history.set(i, entry);
                    return;
                }
            }
            history.add(entry);
        }

        public void removeEntryForDate(String dateStr) {
            if (dateStr == null) return;
            for (int i = history.size() - 1; i >= 0; i--) {
                if (dateStr.equals(history.get(i).date)) {
                    history.remove(i);
                }
            }
        }
    }
    public static final class CycleHelper {
        public static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ISO_LOCAL_DATE;
        public static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm");
        public static final DateTimeFormatter BR_DATE_FMT = DateTimeFormatter.ofPattern("dd/MM/yyyy");

        private CycleHelper() {}

        public static LocalDate parseDate(String s) {
            if (s == null || s.trim().isEmpty()) return null;
            try {
                return LocalDate.parse(s.trim(), DATE_FMT);
            } catch (Exception e) {
                return null;
            }
        }

        public static LocalTime parseTime(String s) {
            if (s == null || s.trim().isEmpty()) return LocalTime.of(21, 0);
            try {
                return LocalTime.parse(s.trim(), TIME_FMT);
            } catch (Exception e) {
                return LocalTime.of(21, 0);
            }
        }

        public static String formatTime(int hour, int minute) {
            return String.format("%02d:%02d", hour, minute);
        }

        public static String formatBrDate(String isoDate) {
            LocalDate d = parseDate(isoDate);
            return d != null ? d.format(BR_DATE_FMT) : isoDate;
        }

        public static String formatDelay(int delayMinutes) {
            if (delayMinutes <= 0) return "No horário";
            int h = delayMinutes / 60;
            int m = delayMinutes % 60;
            if (h > 0 && m > 0) return h + "h " + m + "min de atraso";
            if (h > 0) return h + "h de atraso";
            return m + " min de atraso";
        }

        public static int computeDelayMinutes(String expectedHHmm, String takenHHmm) {
            LocalTime exp = parseTime(expectedHHmm);
            LocalTime tak = parseTime(takenHHmm);
            long diff = ChronoUnit.MINUTES.between(exp, tak);
            return diff > 0 ? (int) diff : 0;
        }

        public static boolean isPauseDay(CicloConfig cfg, LocalDate date) {
            if (cfg == null || cfg.continuousMode || date == null) return false;
            LocalDate start = parseDate(cfg.startDate);
            if (start != null && date.isBefore(start)) return false;

            LocalDate pauseStart = parseDate(cfg.pauseWeekStartDate);
            if (pauseStart != null) {
                long diff = ChronoUnit.DAYS.between(pauseStart, date);
                int mod = Math.floorMod(diff, 28);
                return mod >= 0 && mod < 7;
            }
            if (start != null) {
                long diff = ChronoUnit.DAYS.between(start, date);
                int mod = Math.floorMod(diff, 28);
                return mod >= 21;
            }
            return false;
        }

        public static String getCycleStatusLabel(CicloConfig cfg, LocalDate today) {
            if (cfg == null || !cfg.setupCompleted) return "Ciclo 21";
            LocalDate start = parseDate(cfg.startDate);
            if (start == null) return cfg.continuousMode ? "Uso Contínuo" : "Ciclo 21";
            if (today.isBefore(start)) {
                long daysUntil = ChronoUnit.DAYS.between(today, start);
                return "Inicia em " + daysUntil + (daysUntil == 1 ? " dia" : " dias");
            }
            if (cfg.continuousMode) {
                long day = ChronoUnit.DAYS.between(start, today) + 1;
                return "Contínuo • Dia " + day;
            }
            if (isPauseDay(cfg, today)) {
                LocalDate pauseStart = parseDate(cfg.pauseWeekStartDate);
                int pauseDay = 1;
                if (pauseStart != null) {
                    pauseDay = Math.floorMod(ChronoUnit.DAYS.between(pauseStart, today), 28) + 1;
                } else {
                    pauseDay = Math.floorMod(ChronoUnit.DAYS.between(start, today), 28) - 20;
                }
                return "Pausa • Dia " + pauseDay + "/7";
            }
            LocalDate pauseStart = parseDate(cfg.pauseWeekStartDate);
            if (pauseStart != null) {
                long diff = ChronoUnit.DAYS.between(pauseStart, today);
                int mod = Math.floorMod(diff, 28); // 0..6 pause, 7..27 active (21 days)
                int activeDay = (mod >= 7) ? (mod - 6) : 1;
                return "Cartela • Dia " + activeDay + "/21";
            }
            int mod = Math.floorMod(ChronoUnit.DAYS.between(start, today), 28);
            return "Cartela • Dia " + (mod + 1) + "/21";
        }

        public static String getExpectedTimeForDate(CicloConfig cfg, LocalDate date) {
            if (cfg == null) return "21:00";
            String dateStr = date.format(DATE_FMT);
            if (dateStr.equals(cfg.todayOverrideDate) && cfg.todayOverrideTime != null && !cfg.todayOverrideTime.isEmpty()) {
                return cfg.usualTime != null && !cfg.usualTime.isEmpty() ? cfg.usualTime : cfg.todayOverrideTime;
            }
            return cfg.usualTime != null && !cfg.usualTime.isEmpty() ? cfg.usualTime : "21:00";
        }

        public static String getScheduledAlarmTimeForDate(CicloConfig cfg, LocalDate date) {
            if (cfg == null) return "21:00";
            String dateStr = date.format(DATE_FMT);
            if (dateStr.equals(cfg.todayOverrideDate) && cfg.todayOverrideTime != null && !cfg.todayOverrideTime.isEmpty()) {
                return cfg.todayOverrideTime;
            }
            return cfg.usualTime != null && !cfg.usualTime.isEmpty() ? cfg.usualTime : "21:00";
        }

        public static LocalDateTime getNextAlarmDateTime(CicloConfig cfg, LocalDateTime now) {
            if (cfg == null || !cfg.setupCompleted) return null;
            ZoneId zone = ZoneId.systemDefault();
            long nowMillis = now.atZone(zone).toInstant().toEpochMilli();
            if (cfg.snoozeUntilMillis > nowMillis) {
                return LocalDateTime.ofInstant(Instant.ofEpochMilli(cfg.snoozeUntilMillis), zone);
            }

            LocalDate today = now.toLocalDate();
            LocalDate start = parseDate(cfg.startDate);
            if (start == null) start = today;

            for (int offset = 0; offset <= 60; offset++) {
                LocalDate d = today.plusDays(offset);
                if (d.isBefore(start)) continue;
                if (isPauseDay(cfg, d)) continue;

                String dStr = d.format(DATE_FMT);
                PillLogEntry existing = cfg.findEntryForDate(dStr);
                if (existing != null && (PillLogEntry.STATUS_TAKEN.equals(existing.status)
                        || PillLogEntry.STATUS_FORGOTTEN.equals(existing.status))) {
                    continue;
                }

                LocalTime t = parseTime(getScheduledAlarmTimeForDate(cfg, d));
                LocalDateTime candidate = LocalDateTime.of(d, t);
                if (candidate.isAfter(now)) {
                    return candidate;
                }
            }
            return null;
        }

        public static void populatePastHistoryFromSetup(CicloConfig cfg, LocalDate start, java.util.Set<String> forgottenDates) {
            LocalDate today = LocalDate.now();
            if (start == null || !start.isBefore(today)) return;
            for (LocalDate d = start; d.isBefore(today); d = d.plusDays(1)) {
                String dStr = d.format(DATE_FMT);
                if (isPauseDay(cfg, d)) {
                    cfg.upsertEntry(new PillLogEntry(dStr, PillLogEntry.STATUS_PAUSE, "", "", 0));
                } else if (forgottenDates != null && forgottenDates.contains(dStr)) {
                    cfg.upsertEntry(new PillLogEntry(dStr, PillLogEntry.STATUS_FORGOTTEN, cfg.usualTime, "", 0));
                } else {
                    cfg.upsertEntry(new PillLogEntry(dStr, PillLogEntry.STATUS_TAKEN, cfg.usualTime, cfg.usualTime, 0));
                }
            }
        }
    }
    public static final class CicloStorage {
        public static final String PREFS_NAME = "ciclo21_prefs";
        public static final String DATA_FILE_NAME = "ciclo21_data.json";
        public static final int JSON_SCHEMA_VERSION = 3;

        private static final String KEY_DARK_THEME = "dark_theme";
        private static final String KEY_SETUP_COMPLETED = "setup_completed";

        private CicloStorage() {}

        public static synchronized CicloConfig load(Context context) {
            CicloConfig cfg = new CicloConfig();
            File file = new File(context.getFilesDir(), DATA_FILE_NAME);
            if (file.exists()) {
                try (FileInputStream fis = new FileInputStream(file)) {
                    ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    byte[] buf = new byte[4096];
                    int n;
                    while ((n = fis.read(buf)) != -1) {
                        bos.write(buf, 0, n);
                    }
                    String raw = bos.toString(StandardCharsets.UTF_8.name());
                    CicloConfig parsed = fromJson(raw);
                    if (parsed != null) {
                        sortHistoryDesc(parsed);
                        return parsed;
                    }
                } catch (Exception ignored) {
                }
            }
            SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            cfg.darkTheme = prefs.getBoolean(KEY_DARK_THEME, true);
            cfg.setupCompleted = prefs.getBoolean(KEY_SETUP_COMPLETED, false);
            return cfg;
        }

        public static synchronized void save(Context context, CicloConfig cfg) {
            if (cfg == null) return;
            sortHistoryDesc(cfg);
            String json = toJson(cfg);
            File file = new File(context.getFilesDir(), DATA_FILE_NAME);
            try (FileOutputStream fos = new FileOutputStream(file, false)) {
                fos.write(json.getBytes(StandardCharsets.UTF_8));
                fos.getFD().sync();
            } catch (Exception ignored) {
            }
            SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            prefs.edit()
                    .putBoolean(KEY_DARK_THEME, cfg.darkTheme)
                    .putBoolean(KEY_SETUP_COMPLETED, cfg.setupCompleted)
                    .apply();

            BackupManager.dataChanged(context.getPackageName());
        }

        public static void sortHistoryDesc(CicloConfig cfg) {
            if (cfg == null || cfg.history == null) return;
            Collections.sort(cfg.history, new Comparator<PillLogEntry>() {
                @Override
                public int compare(PillLogEntry a, PillLogEntry b) {
                    String da = a.date != null ? a.date : "";
                    String db = b.date != null ? b.date : "";
                    return db.compareTo(da);
                }
            });
        }

        public static String toJson(CicloConfig cfg) {
            try {
                JSONObject root = new JSONObject();
                root.put("schemaVersion", JSON_SCHEMA_VERSION);
                root.put("app", "Ciclo21");
                root.put("exportedAt", System.currentTimeMillis());

                JSONObject configObj = new JSONObject();
                configObj.put("setupCompleted", cfg.setupCompleted);
                configObj.put("continuousMode", cfg.continuousMode);
                configObj.put("startDate", cfg.startDate != null ? cfg.startDate : "");
                configObj.put("pauseWeekStartDate", cfg.pauseWeekStartDate != null ? cfg.pauseWeekStartDate : "");
                configObj.put("usualTime", cfg.usualTime != null ? cfg.usualTime : "21:00");
                configObj.put("todayOverrideTime", cfg.todayOverrideTime != null ? cfg.todayOverrideTime : "");
                configObj.put("todayOverrideDate", cfg.todayOverrideDate != null ? cfg.todayOverrideDate : "");
                configObj.put("snoozeCount", cfg.snoozeCount);
                configObj.put("snoozeUntilMillis", cfg.snoozeUntilMillis);
                configObj.put("darkTheme", cfg.darkTheme);
                root.put("config", configObj);

                JSONArray arr = new JSONArray();
                for (PillLogEntry e : cfg.history) {
                    JSONObject item = new JSONObject();
                    item.put("date", e.date != null ? e.date : "");
                    item.put("status", e.status != null ? e.status : PillLogEntry.STATUS_TAKEN);
                    item.put("expectedTime", e.expectedTime != null ? e.expectedTime : "");
                    item.put("takenTime", e.takenTime != null ? e.takenTime : "");
                    item.put("delayMinutes", e.delayMinutes);
                    arr.put(item);
                }
                root.put("history", arr);
                return root.toString(2);
            } catch (Exception e) {
                return "{}";
            }
        }

        public static CicloConfig fromJson(String json) {
            if (json == null || json.trim().isEmpty()) return null;
            try {
                JSONObject root = new JSONObject(json);
                CicloConfig cfg = new CicloConfig();
                JSONObject c = root.has("config") ? root.getJSONObject("config") : root;
                cfg.setupCompleted = c.optBoolean("setupCompleted", false);
                cfg.continuousMode = c.optBoolean("continuousMode", false);
                cfg.startDate = c.optString("startDate", "");
                cfg.pauseWeekStartDate = c.optString("pauseWeekStartDate", "");
                cfg.usualTime = c.optString("usualTime", "21:00");
                cfg.todayOverrideTime = c.optString("todayOverrideTime", "");
                cfg.todayOverrideDate = c.optString("todayOverrideDate", "");
                cfg.snoozeCount = c.optInt("snoozeCount", 0);
                cfg.snoozeUntilMillis = c.optLong("snoozeUntilMillis", 0L);
                cfg.darkTheme = c.optBoolean("darkTheme", true);

                JSONArray arr = root.optJSONArray("history");
                if (arr != null) {
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject item = arr.optJSONObject(i);
                        if (item == null) continue;
                        String date = item.optString("date", "");
                        if (date.isEmpty()) continue;
                        PillLogEntry e = new PillLogEntry(
                                date,
                                item.optString("status", PillLogEntry.STATUS_TAKEN),
                                item.optString("expectedTime", cfg.usualTime),
                                item.optString("takenTime", ""),
                                item.optInt("delayMinutes", 0)
                        );
                        cfg.history.add(e);
                    }
                }
                sortHistoryDesc(cfg);
                return cfg;
            } catch (Exception e) {
                return null;
            }
        }

        public static boolean importJson(Context context, String json, boolean merge) {
            CicloConfig incoming = fromJson(json);
            if (incoming == null) return false;
            if (!merge) {
                save(context, incoming);
                return true;
            }
            CicloConfig current = load(context);
            if (incoming.setupCompleted) {
                current.setupCompleted = true;
                if (!incoming.startDate.isEmpty()) current.startDate = incoming.startDate;
                current.continuousMode = incoming.continuousMode;
                if (!incoming.pauseWeekStartDate.isEmpty()) current.pauseWeekStartDate = incoming.pauseWeekStartDate;
                if (!incoming.usualTime.isEmpty()) current.usualTime = incoming.usualTime;
            }
            for (PillLogEntry e : incoming.history) {
                current.upsertEntry(e);
            }
            save(context, current);
            return true;
        }
    }
    public static class CicloBackupAgent extends BackupAgentHelper {
        private static final String PREFS_BACKUP_KEY = "ciclo21_prefs_key";
        private static final String FILES_BACKUP_KEY = "ciclo21_files_key";

        @Override
        public void onCreate() {
            addHelper(PREFS_BACKUP_KEY, new SharedPreferencesBackupHelper(this, CicloStorage.PREFS_NAME));
            addHelper(FILES_BACKUP_KEY, new FileBackupHelper(this, CicloStorage.DATA_FILE_NAME));
        }
    }
    public static final class PermissionHelper {
        public static final int REQ_POST_NOTIFICATIONS = 1001;

        private PermissionHelper() {}

        public static boolean isIgnoringBatteryOptimizations(Context ctx) {
            PowerManager pm = ctx.getSystemService(PowerManager.class);
            return pm != null && pm.isIgnoringBatteryOptimizations(ctx.getPackageName());
        }

        public static boolean canScheduleExactAlarms(Context ctx) {
            AlarmManager am = ctx.getSystemService(AlarmManager.class);
            return am != null && am.canScheduleExactAlarms();
        }

        public static boolean hasNotificationPermission(Context ctx) {
            return ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    == PackageManager.PERMISSION_GRANTED;
        }

        public static boolean canUseFullScreenIntent(Context ctx) {
            NotificationManager nm = ctx.getSystemService(NotificationManager.class);
            return nm != null && nm.canUseFullScreenIntent();
        }

        public static boolean allCriticalGranted(Context ctx) {
            return isIgnoringBatteryOptimizations(ctx)
                    && canScheduleExactAlarms(ctx)
                    && hasNotificationPermission(ctx)
                    && canUseFullScreenIntent(ctx);
        }

        public static void requestIgnoreBatteryOptimizations(Activity activity) {
            try {
                Intent intent = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
                intent.setData(Uri.parse("package:" + activity.getPackageName()));
                activity.startActivity(intent);
            } catch (Exception e) {
                Intent fallback = new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS);
                activity.startActivity(fallback);
            }
        }

        public static void requestExactAlarmPermission(Activity activity) {
            try {
                Intent intent = new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM);
                intent.setData(Uri.parse("package:" + activity.getPackageName()));
                activity.startActivity(intent);
            } catch (Exception ignored) {
            }
        }

        public static void requestNotificationPermission(Activity activity) {
            if (!hasNotificationPermission(activity)) {
                if (activity.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) {
                    activity.requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_POST_NOTIFICATIONS);
                } else {
                    activity.requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_POST_NOTIFICATIONS);
                }
            }
        }

        public static void openNotificationSettings(Activity activity) {
            try {
                Intent intent = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
                intent.putExtra(Settings.EXTRA_APP_PACKAGE, activity.getPackageName());
                activity.startActivity(intent);
            } catch (Exception ignored) {
            }
        }

        public static void requestFullScreenIntentPermission(Activity activity) {
            try {
                Intent intent = new Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT);
                intent.setData(Uri.parse("package:" + activity.getPackageName()));
                activity.startActivity(intent);
            } catch (Exception ignored) {
            }
        }
    }
    public static final class AlarmScheduler {
        private static final int ALARM_REQUEST_CODE = 2101;
        private static final int SHOW_REQUEST_CODE = 2102;
        public static final long SNOOZE_INTERVAL_MS = 10L * 60L * 1000L;

        private AlarmScheduler() {}

        public static void scheduleNextAlarm(Context context) {
            CicloConfig cfg = CicloStorage.load(context);
            cancelAlarm(context);
            if (!cfg.setupCompleted) return;

            LocalDateTime next = CycleHelper.getNextAlarmDateTime(cfg, LocalDateTime.now());
            if (next == null) return;

            long triggerAtMillis = next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
            scheduleExactAt(context, triggerAtMillis);
        }

        private static void scheduleExactAt(Context context, long triggerAtMillis) {
            AlarmManager am = context.getSystemService(AlarmManager.class);
            if (am == null) return;

            Intent alarmIntent = new Intent(context, AlarmReceiver.class);
            alarmIntent.setAction(AlarmForegroundService.ACTION_START_ALARM);
            PendingIntent pi = PendingIntent.getBroadcast(
                    context,
                    ALARM_REQUEST_CODE,
                    alarmIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
            );

            Intent showIntent = new Intent(context, MainActivity.class);
            PendingIntent showPi = PendingIntent.getActivity(
                    context,
                    SHOW_REQUEST_CODE,
                    showIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
            );

            AlarmManager.AlarmClockInfo clockInfo = new AlarmManager.AlarmClockInfo(triggerAtMillis, showPi);
            try {
                am.setAlarmClock(clockInfo, pi);
            } catch (SecurityException e) {
                // Fallback caso permissão de alarme exato tenha sido revogada manualmente
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi);
            }
        }

        public static void cancelAlarm(Context context) {
            AlarmManager am = context.getSystemService(AlarmManager.class);
            if (am == null) return;
            Intent alarmIntent = new Intent(context, AlarmReceiver.class);
            alarmIntent.setAction(AlarmForegroundService.ACTION_START_ALARM);
            PendingIntent pi = PendingIntent.getBroadcast(
                    context,
                    ALARM_REQUEST_CODE,
                    alarmIntent,
                    PendingIntent.FLAG_NO_CREATE | PendingIntent.FLAG_IMMUTABLE
            );
            if (pi != null) {
                am.cancel(pi);
                pi.cancel();
            }
        }

        public static void snooze10Minutes(Context context) {
            CicloConfig cfg = CicloStorage.load(context);
            cfg.snoozeCount = cfg.snoozeCount + 1;
            long targetMillis = System.currentTimeMillis() + SNOOZE_INTERVAL_MS;
            cfg.snoozeUntilMillis = targetMillis;
            CicloStorage.save(context, cfg);

            stopAlarmService(context);
            scheduleExactAt(context, targetMillis);
        }

        public static void markTakenToday(Context context) {
            CicloConfig cfg = CicloStorage.load(context);
            LocalDate today = LocalDate.now();
            LocalTime nowTime = LocalTime.now();
            String todayStr = today.format(CycleHelper.DATE_FMT);
            String takenHHmm = nowTime.format(CycleHelper.TIME_FMT);
            String expectedHHmm = CycleHelper.getExpectedTimeForDate(cfg, today);
            int delay = CycleHelper.computeDelayMinutes(expectedHHmm, takenHHmm);

            cfg.upsertEntry(new PillLogEntry(
                    todayStr,
                    PillLogEntry.STATUS_TAKEN,
                    expectedHHmm,
                    takenHHmm,
                    delay
            ));

            cfg.snoozeCount = 0;
            cfg.snoozeUntilMillis = 0L;
            if (todayStr.equals(cfg.todayOverrideDate)) {
                cfg.todayOverrideDate = "";
                cfg.todayOverrideTime = "";
            }
            CicloStorage.save(context, cfg);

            stopAlarmService(context);
            scheduleNextAlarm(context);
        }

        public static void stopAlarmService(Context context) {
            Intent stopIntent = new Intent(context, AlarmForegroundService.class);
            stopIntent.setAction(AlarmForegroundService.ACTION_STOP_ALARM);
            context.startService(stopIntent);
        }

        public static void triggerTestAlarm(Context context) {
            Intent startIntent = new Intent(context, AlarmForegroundService.class);
            startIntent.setAction(AlarmForegroundService.ACTION_START_ALARM);
            context.startForegroundService(startIntent);
        }
    }
    public static class AlarmReceiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context context, Intent intent) {
            PowerManager pm = context.getSystemService(PowerManager.class);
            PowerManager.WakeLock wl = null;
            if (pm != null) {
                wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Ciclo21:AlarmReceiverLock");
                wl.acquire(15_000L);
            }
            try {
                Intent serviceIntent = new Intent(context, AlarmForegroundService.class);
                serviceIntent.setAction(AlarmForegroundService.ACTION_START_ALARM);
                context.startForegroundService(serviceIntent);
            } finally {
                if (wl != null && wl.isHeld()) {
                    wl.release();
                }
            }
        }
    }
    public static class BootReceiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null || intent.getAction() == null) return;
            AlarmScheduler.scheduleNextAlarm(context);
        }
    }
    public static class AlarmForegroundService extends Service {
        public static final String ACTION_START_ALARM = "br.com.ciclo21.action.START_ALARM";
        public static final String ACTION_STOP_ALARM = "br.com.ciclo21.action.STOP_ALARM";
        private static final int NOTIFICATION_ID = 2121;

        private MediaPlayer mediaPlayer;
        private Vibrator vibrator;
        private PowerManager.WakeLock wakeLock;
        private boolean isRinging = false;

        @Override
        public IBinder onBind(Intent intent) {
            return null;
        }

        @Override
        public int onStartCommand(Intent intent, int flags, int startId) {
            String action = intent != null ? intent.getAction() : ACTION_START_ALARM;
            if (ACTION_STOP_ALARM.equals(action)) {
                stopRinging();
                stopForeground(STOP_FOREGROUND_REMOVE);
                stopSelf();
                return START_NOT_STICKY;
            }

            startForegroundAlarm();
            return START_STICKY;
        }

        private void startForegroundAlarm() {
            Intent fullScreenIntent = new Intent(this, AlarmActivity.class);
            fullScreenIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP);

            PendingIntent fullScreenPi = PendingIntent.getActivity(
                    this,
                    2103,
                    fullScreenIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
            );

            Notification notification = new Notification.Builder(this, Ciclo21.CHANNEL_ALARM_ID)
                    .setSmallIcon(R.drawable.ic_notification)
                    .setContentTitle("Hora do Ciclo 21")
                    .setContentText("Toque para confirmar se você já tomou o anticoncepcional")
                    .setCategory(Notification.CATEGORY_ALARM)
                    .setVisibility(Notification.VISIBILITY_PUBLIC)
                    .setOngoing(true)
                    .setAutoCancel(false)
                    .setFullScreenIntent(fullScreenPi, true)
                    .setContentIntent(fullScreenPi)
                    .build();

            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);

            if (!isRinging) {
                isRinging = true;
                acquireWakeLock();
                startAlarmAudio();
                startVibration();
            }

            startActivity(fullScreenIntent);
        }

        private void acquireWakeLock() {
            PowerManager pm = getSystemService(PowerManager.class);
            if (pm != null && wakeLock == null) {
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Ciclo21:RingingLock");
                wakeLock.acquire(10 * 60 * 1000L);
            }
        }

        private void startAlarmAudio() {
            try {
                Uri alarmUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
                if (alarmUri == null) {
                    alarmUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE);
                }
                if (alarmUri == null) {
                    alarmUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
                }
                if (alarmUri == null) return;

                mediaPlayer = new MediaPlayer();
                mediaPlayer.setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build());
                mediaPlayer.setDataSource(this, alarmUri);
                mediaPlayer.setLooping(true);
                mediaPlayer.prepare();
                mediaPlayer.start();
            } catch (Exception ignored) {
            }
        }

        private void startVibration() {
            try {
                VibratorManager vm = getSystemService(VibratorManager.class);
                if (vm != null) {
                    vibrator = vm.getDefaultVibrator();
                    long[] pattern = {0, 600, 400, 600, 800};
                    vibrator.vibrate(VibrationEffect.createWaveform(pattern, 0));
                }
            } catch (Exception ignored) {
            }
        }

        private void stopRinging() {
            isRinging = false;
            if (mediaPlayer != null) {
                try {
                    if (mediaPlayer.isPlaying()) mediaPlayer.stop();
                    mediaPlayer.release();
                } catch (Exception ignored) {
                }
                mediaPlayer = null;
            }
            if (vibrator != null) {
                try {
                    vibrator.cancel();
                } catch (Exception ignored) {
                }
                vibrator = null;
            }
            if (wakeLock != null && wakeLock.isHeld()) {
                try {
                    wakeLock.release();
                } catch (Exception ignored) {
                }
                wakeLock = null;
            }
        }

        @Override
        public void onDestroy() {
            stopRinging();
            super.onDestroy();
        }
    }
    public static final class MonokaiTheme {
        public final boolean dark;
        public final int bg;
        public final int surface;
        public final int surfaceElevated;
        public final int border;
        public final int textPrimary;
        public final int textSecondary;
        public final int pink;
        public final int orange;
        public final int yellow;
        public final int green;
        public final int cyan;
        public final int purple;
        public final int textOnAccent;

        private MonokaiTheme(boolean dark) {
            this.dark = dark;
            if (dark) {
                this.bg = Color.parseColor("#2D2A2E");
                this.surface = Color.parseColor("#403E41");
                this.surfaceElevated = Color.parseColor("#49474A");
                this.border = Color.parseColor("#5B595C");
                this.textPrimary = Color.parseColor("#FCFCFA");
                this.textSecondary = Color.parseColor("#939293");
                this.pink = Color.parseColor("#FF6188");
                this.orange = Color.parseColor("#FC9867");
                this.yellow = Color.parseColor("#FFD866");
                this.green = Color.parseColor("#A9DC76");
                this.cyan = Color.parseColor("#78DCE8");
                this.purple = Color.parseColor("#AB9DF2");
                this.textOnAccent = Color.parseColor("#2D2A2E");
            } else {
                this.bg = Color.parseColor("#FAF4F2");
                this.surface = Color.parseColor("#FFFFFF");
                this.surfaceElevated = Color.parseColor("#EFECEB");
                this.border = Color.parseColor("#D9D4D2");
                this.textPrimary = Color.parseColor("#2D2A2E");
                this.textSecondary = Color.parseColor("#727072");
                this.pink = Color.parseColor("#E14775");
                this.orange = Color.parseColor("#E06D32");
                this.yellow = Color.parseColor("#B88400");
                this.green = Color.parseColor("#529428");
                this.cyan = Color.parseColor("#1C8CA8");
                this.purple = Color.parseColor("#7E68D6");
                this.textOnAccent = Color.parseColor("#FFFFFF");
            }
        }

        public static MonokaiTheme of(boolean dark) {
            return new MonokaiTheme(dark);
        }

        public static int dp(Context ctx, float dp) {
            return Math.round(TypedValue.applyDimension(
                    TypedValue.COMPLEX_UNIT_DIP, dp, ctx.getResources().getDisplayMetrics()));
        }

        public static Drawable roundRect(Context ctx, int fillColor, int strokeColor, float strokeDp, float radiusDp) {
            GradientDrawable gd = new GradientDrawable();
            gd.setColor(fillColor);
            gd.setCornerRadius(dp(ctx, radiusDp));
            if (strokeDp > 0 && strokeColor != 0) {
                gd.setStroke(dp(ctx, strokeDp), strokeColor);
            }
            return gd;
        }

        public static Drawable rippleRoundRect(Context ctx, int fillColor, int strokeColor, float strokeDp, float radiusDp) {
            Drawable base = roundRect(ctx, fillColor, strokeColor, strokeDp, radiusDp);
            int rippleColor = Color.argb(55, 255, 255, 255);
            return new RippleDrawable(ColorStateList.valueOf(rippleColor), base, null);
        }

        public static int withAlpha(int color, int alpha) {
            return Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color));
        }

        public static void setupWindow(Activity activity, View rootView, boolean dark) {
            MonokaiTheme theme = of(dark);
            Window window = activity.getWindow();
            window.setDecorFitsSystemWindows(false);
            rootView.setBackgroundColor(theme.bg);

            WindowInsetsController controller = window.getInsetsController();
            if (controller != null) {
                int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                controller.setSystemBarsAppearance(dark ? 0 : mask, mask);
            }

            rootView.setOnApplyWindowInsetsListener((v, insets) -> {
                Insets sys = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout()
                );
                v.setPadding(sys.left, sys.top, sys.right, sys.bottom);
                return WindowInsets.CONSUMED;
            });
            rootView.requestApplyInsets();
        }
    }
    public static class MonokaiIconView extends View {
        public enum Icon {
            GEAR, BACK, BELL, PILL, CALENDAR, CLOCK, CHECK, WARNING, SUN, MOON, CHEVRON_DOWN
        }

        private Icon icon;
        private int color;
        private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        public MonokaiIconView(Context context, Icon icon, int color) {
            super(context);
            this.icon = icon;
            this.color = color;
            strokePaint.setStyle(Paint.Style.STROKE);
            strokePaint.setStrokeCap(Paint.Cap.ROUND);
            strokePaint.setStrokeJoin(Paint.Join.ROUND);
            fillPaint.setStyle(Paint.Style.FILL);
        }

        public void setIcon(Icon icon) {
            this.icon = icon;
            invalidate();
        }

        public void setColor(int color) {
            this.color = color;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth();
            float h = getHeight();
            float s = Math.min(w, h);
            float cx = w / 2f;
            float cy = h / 2f;
            float sw = Math.max(2f, s * 0.085f);

            strokePaint.setColor(color);
            strokePaint.setStrokeWidth(sw);
            fillPaint.setColor(color);

            switch (icon) {
                case GEAR: {
                    float rOuter = s * 0.36f;
                    float rInner = s * 0.16f;
                    for (int i = 0; i < 8; i++) {
                        double ang = Math.toRadians(i * 45.0);
                        float x1 = cx + (float) Math.cos(ang) * (rOuter * 0.72f);
                        float y1 = cy + (float) Math.sin(ang) * (rOuter * 0.72f);
                        float x2 = cx + (float) Math.cos(ang) * rOuter;
                        float y2 = cy + (float) Math.sin(ang) * rOuter;
                        canvas.drawLine(x1, y1, x2, y2, strokePaint);
                    }
                    canvas.drawCircle(cx, cy, rOuter * 0.68f, strokePaint);
                    canvas.drawCircle(cx, cy, rInner, strokePaint);
                    break;
                }
                case BACK: {
                    float d = s * 0.25f;
                    canvas.drawLine(cx + d, cy, cx - d, cy, strokePaint);
                    canvas.drawLine(cx - d, cy, cx - d * 0.1f, cy - d * 0.85f, strokePaint);
                    canvas.drawLine(cx - d, cy, cx - d * 0.1f, cy + d * 0.85f, strokePaint);
                    break;
                }
                case BELL: {
                    Path p = new Path();
                    p.moveTo(cx - s * 0.26f, cy + s * 0.18f);
                    p.lineTo(cx - s * 0.20f, cy - s * 0.08f);
                    p.quadTo(cx - s * 0.18f, cy - s * 0.30f, cx, cy - s * 0.30f);
                    p.quadTo(cx + s * 0.18f, cy - s * 0.30f, cx + s * 0.20f, cy - s * 0.08f);
                    p.lineTo(cx + s * 0.26f, cy + s * 0.18f);
                    p.close();
                    canvas.drawPath(p, strokePaint);
                    canvas.drawArc(new RectF(cx - s * 0.08f, cy + s * 0.18f, cx + s * 0.08f, cy + s * 0.32f),
                            0, 180, false, strokePaint);
                    break;
                }
                case PILL: {
                    canvas.save();
                    canvas.rotate(-35f, cx, cy);
                    RectF r = new RectF(cx - s * 0.30f, cy - s * 0.14f, cx + s * 0.30f, cy + s * 0.14f);
                    canvas.drawRoundRect(r, s * 0.14f, s * 0.14f, strokePaint);
                    canvas.drawLine(cx, cy - s * 0.14f, cx, cy + s * 0.14f, strokePaint);
                    canvas.restore();
                    break;
                }
                case CALENDAR: {
                    RectF r = new RectF(cx - s * 0.28f, cy - s * 0.24f, cx + s * 0.28f, cy + s * 0.28f);
                    canvas.drawRoundRect(r, s * 0.08f, s * 0.08f, strokePaint);
                    canvas.drawLine(r.left, cy - s * 0.08f, r.right, cy - s * 0.08f, strokePaint);
                    canvas.drawLine(cx - s * 0.14f, cy - s * 0.32f, cx - s * 0.14f, cy - s * 0.18f, strokePaint);
                    canvas.drawLine(cx + s * 0.14f, cy - s * 0.32f, cx + s * 0.14f, cy - s * 0.18f, strokePaint);
                    break;
                }
                case CLOCK: {
                    canvas.drawCircle(cx, cy, s * 0.30f, strokePaint);
                    canvas.drawLine(cx, cy, cx, cy - s * 0.16f, strokePaint);
                    canvas.drawLine(cx, cy, cx + s * 0.13f, cy + s * 0.06f, strokePaint);
                    break;
                }
                case CHECK: {
                    Path p = new Path();
                    p.moveTo(cx - s * 0.24f, cy + s * 0.02f);
                    p.lineTo(cx - s * 0.05f, cy + s * 0.20f);
                    p.lineTo(cx + s * 0.26f, cy - s * 0.18f);
                    canvas.drawPath(p, strokePaint);
                    break;
                }
                case WARNING: {
                    Path p = new Path();
                    p.moveTo(cx, cy - s * 0.28f);
                    p.lineTo(cx + s * 0.30f, cy + s * 0.24f);
                    p.lineTo(cx - s * 0.30f, cy + s * 0.24f);
                    p.close();
                    canvas.drawPath(p, strokePaint);
                    canvas.drawLine(cx, cy - s * 0.08f, cx, cy + s * 0.08f, strokePaint);
                    canvas.drawCircle(cx, cy + s * 0.16f, sw * 0.5f, fillPaint);
                    break;
                }
                case SUN: {
                    canvas.drawCircle(cx, cy, s * 0.16f, strokePaint);
                    for (int i = 0; i < 8; i++) {
                        double ang = Math.toRadians(i * 45.0);
                        float x1 = cx + (float) Math.cos(ang) * (s * 0.25f);
                        float y1 = cy + (float) Math.sin(ang) * (s * 0.25f);
                        float x2 = cx + (float) Math.cos(ang) * (s * 0.34f);
                        float y2 = cy + (float) Math.sin(ang) * (s * 0.34f);
                        canvas.drawLine(x1, y1, x2, y2, strokePaint);
                    }
                    break;
                }
                case MOON: {
                    Path p = new Path();
                    p.addCircle(cx, cy, s * 0.26f, Path.Direction.CW);
                    Path cut = new Path();
                    cut.addCircle(cx + s * 0.13f, cy - s * 0.10f, s * 0.22f, Path.Direction.CW);
                    p.op(cut, Path.Op.DIFFERENCE);
                    canvas.drawPath(p, fillPaint);
                    break;
                }
                case CHEVRON_DOWN: {
                    Path p = new Path();
                    p.moveTo(cx - s * 0.22f, cy - s * 0.08f);
                    p.lineTo(cx, cy + s * 0.14f);
                    p.lineTo(cx + s * 0.22f, cy - s * 0.08f);
                    canvas.drawPath(p, strokePaint);
                    break;
                }
            }
        }
    }
    public static final class MonokaiWidgets {
        private MonokaiWidgets() {}

        public static TextView createText(Context ctx, String text, float sp, int color, boolean bold) {
            TextView tv = new TextView(ctx);
            tv.setText(text);
            tv.setTextSize(sp);
            tv.setTextColor(color);
            if (bold) tv.setTypeface(Typeface.DEFAULT_BOLD);
            return tv;
        }

        public static LinearLayout createCard(Context ctx, MonokaiTheme theme) {
            LinearLayout card = new LinearLayout(ctx);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackground(MonokaiTheme.roundRect(ctx, theme.surface, theme.border, 1f, 14f));
            int p = MonokaiTheme.dp(ctx, 16f);
            card.setPadding(p, p, p, p);
            return card;
        }

        public static TextView createButton(Context ctx, String text, int bgColor, int textColor, View.OnClickListener listener) {
            TextView btn = new TextView(ctx);
            btn.setText(text);
            btn.setTextSize(15f);
            btn.setTypeface(Typeface.DEFAULT_BOLD);
            btn.setTextColor(textColor);
            btn.setGravity(Gravity.CENTER);
            btn.setBackground(MonokaiTheme.rippleRoundRect(ctx, bgColor, 0, 0, 12f));
            int px = MonokaiTheme.dp(ctx, 18f);
            int py = MonokaiTheme.dp(ctx, 14f);
            btn.setPadding(px, py, px, py);
            btn.setClickable(true);
            btn.setFocusable(true);
            btn.setOnClickListener(listener);
            return btn;
        }

        public static TextView createOutlineButton(Context ctx, MonokaiTheme theme, String text, int accentColor, View.OnClickListener listener) {
            TextView btn = new TextView(ctx);
            btn.setText(text);
            btn.setTextSize(14f);
            btn.setTypeface(Typeface.DEFAULT_BOLD);
            btn.setTextColor(accentColor);
            btn.setGravity(Gravity.CENTER);
            btn.setBackground(MonokaiTheme.rippleRoundRect(
                    ctx,
                    MonokaiTheme.withAlpha(accentColor, 22),
                    accentColor,
                    1.2f,
                    12f
            ));
            int px = MonokaiTheme.dp(ctx, 16f);
            int py = MonokaiTheme.dp(ctx, 12f);
            btn.setPadding(px, py, px, py);
            btn.setClickable(true);
            btn.setFocusable(true);
            btn.setOnClickListener(listener);
            return btn;
        }

        public static TextView createBadge(Context ctx, String text, int accentColor) {
            TextView badge = new TextView(ctx);
            badge.setText(text);
            badge.setTextSize(12f);
            badge.setTypeface(Typeface.DEFAULT_BOLD);
            badge.setTextColor(accentColor);
            badge.setBackground(MonokaiTheme.roundRect(
                    ctx,
                    MonokaiTheme.withAlpha(accentColor, 34),
                    MonokaiTheme.withAlpha(accentColor, 110),
                    1f,
                    999f
            ));
            int px = MonokaiTheme.dp(ctx, 10f);
            int py = MonokaiTheme.dp(ctx, 4f);
            badge.setPadding(px, py, px, py);
            return badge;
        }

        public static View createSpacer(Context ctx, float heightDp) {
            View v = new View(ctx);
            v.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, MonokaiTheme.dp(ctx, heightDp)));
            return v;
        }

        // Custom Toast no estilo Monokai Pro (sem android.widget.Toast)
        public static void showToast(Activity activity, MonokaiTheme theme, String message, int accentColor) {
            ViewGroup root = activity.findViewById(android.R.id.content);
            if (root == null) return;

            final FrameLayout overlay = new FrameLayout(activity);
            FrameLayout.LayoutParams pillLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL
            );
            pillLp.bottomMargin = MonokaiTheme.dp(activity, 36f);
            pillLp.leftMargin = MonokaiTheme.dp(activity, 24f);
            pillLp.rightMargin = MonokaiTheme.dp(activity, 24f);

            TextView pill = new TextView(activity);
            pill.setText(message);
            pill.setTextSize(13f);
            pill.setTypeface(Typeface.DEFAULT_BOLD);
            pill.setTextColor(theme.textPrimary);
            pill.setBackground(MonokaiTheme.roundRect(activity, theme.surfaceElevated, accentColor, 1.5f, 999f));
            int px = MonokaiTheme.dp(activity, 18f);
            int py = MonokaiTheme.dp(activity, 10f);
            pill.setPadding(px, py, px, py);
            pill.setElevation(MonokaiTheme.dp(activity, 8f));
            overlay.addView(pill, pillLp);

            root.addView(overlay, new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            new Handler(Looper.getMainLooper()).postDelayed(() -> {
                if (overlay.getParent() != null) {
                    root.removeView(overlay);
                }
            }, 2600L);
        }

        // Custom Switch desenhado em Canvas
        public static class MonokaiSwitch extends View {
            private boolean checked;
            private MonokaiTheme theme;
            private OnCheckedChangeListener listener;
            private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

            public interface OnCheckedChangeListener {
                void onChanged(boolean checked);
            }

            public MonokaiSwitch(Context ctx, MonokaiTheme theme, boolean initial) {
                super(ctx);
                this.theme = theme;
                this.checked = initial;
                setClickable(true);
                setOnClickListener(v -> {
                    checked = !checked;
                    invalidate();
                    if (listener != null) listener.onChanged(checked);
                });
            }

            public void setChecked(boolean checked) {
                this.checked = checked;
                invalidate();
            }

            public boolean isChecked() {
                return checked;
            }

            public void setOnCheckedChangeListener(OnCheckedChangeListener listener) {
                this.listener = listener;
            }

            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                setMeasuredDimension(MonokaiTheme.dp(getContext(), 50f), MonokaiTheme.dp(getContext(), 28f));
            }

            @Override
            protected void onDraw(Canvas canvas) {
                float w = getWidth();
                float h = getHeight();
                float r = h / 2f;

                paint.setStyle(Paint.Style.FILL);
                paint.setColor(checked ? theme.green : theme.border);
                canvas.drawRoundRect(new RectF(0, 0, w, h), r, r, paint);

                float pad = h * 0.14f;
                float thumbR = (h - 2 * pad) / 2f;
                float cx = checked ? (w - pad - thumbR) : (pad + thumbR);
                paint.setColor(checked ? theme.textOnAccent : theme.textPrimary);
                canvas.drawCircle(cx, h / 2f, thumbR, paint);
            }
        }

        // Custom Dropdown (sem Spinner padrão)
        public static LinearLayout createDropdown(
                Activity activity,
                MonokaiTheme theme,
                String selectedText,
                List<String> options,
                OnOptionSelected onSelected
        ) {
            LinearLayout box = new LinearLayout(activity);
            box.setOrientation(LinearLayout.HORIZONTAL);
            box.setGravity(Gravity.CENTER_VERTICAL);
            box.setBackground(MonokaiTheme.rippleRoundRect(activity, theme.surfaceElevated, theme.border, 1f, 10f));
            int px = MonokaiTheme.dp(activity, 14f);
            int py = MonokaiTheme.dp(activity, 12f);
            box.setPadding(px, py, px, py);

            TextView label = createText(activity, selectedText, 14f, theme.textPrimary, true);
            label.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            box.addView(label);

            MonokaiIconView chevron = new MonokaiIconView(activity, MonokaiIconView.Icon.CHEVRON_DOWN, theme.textSecondary);
            int iconSize = MonokaiTheme.dp(activity, 18f);
            box.addView(chevron, new LinearLayout.LayoutParams(iconSize, iconSize));

            box.setOnClickListener(v -> showModalList(activity, theme, "Selecionar opção", options, idx -> {
                label.setText(options.get(idx));
                onSelected.onSelect(idx);
            }));
            return box;
        }

        public interface OnOptionSelected {
            void onSelect(int index);
        }

        public static void showModalList(
                Activity activity,
                MonokaiTheme theme,
                String title,
                List<String> options,
                OnOptionSelected onSelected
        ) {
            ViewGroup root = activity.findViewById(android.R.id.content);
            if (root == null) return;

            FrameLayout backdrop = new FrameLayout(activity);
            backdrop.setBackgroundColor(MonokaiTheme.withAlpha(0xFF000000, 165));
            backdrop.setClickable(true);

            LinearLayout card = createCard(activity, theme);
            card.setElevation(MonokaiTheme.dp(activity, 12f));
            FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER
            );
            int m = MonokaiTheme.dp(activity, 24f);
            cardLp.setMargins(m, m, m, m);

            TextView titleTv = createText(activity, title, 16f, theme.textPrimary, true);
            card.addView(titleTv);
            card.addView(createSpacer(activity, 12f));

            for (int i = 0; i < options.size(); i++) {
                final int idx = i;
                TextView opt = createOutlineButton(activity, theme, options.get(i), theme.textPrimary, v -> {
                    root.removeView(backdrop);
                    onSelected.onSelect(idx);
                });
                LinearLayout.LayoutParams optLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                optLp.bottomMargin = MonokaiTheme.dp(activity, 8f);
                card.addView(opt, optLp);
            }

            TextView cancel = createOutlineButton(activity, theme, "Cancelar", theme.textSecondary,
                    v -> root.removeView(backdrop));
            card.addView(cancel);

            backdrop.setOnClickListener(v -> root.removeView(backdrop));
            backdrop.addView(card, cardLp);
            root.addView(backdrop, new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }

        public interface OnTimePicked {
            void onTime(String hhmm);
        }

        // Custom TimePicker Modal no estilo Monokai Pro (sem TimePickerDialog)
        public static void showTimePickerModal(
                Activity activity,
                MonokaiTheme theme,
                String title,
                String initialHHmm,
                OnTimePicked callback
        ) {
            ViewGroup root = activity.findViewById(android.R.id.content);
            if (root == null) return;

            final int[] hour = {21};
            final int[] min = {0};
            try {
                String[] parts = initialHHmm.split(":");
                hour[0] = Integer.parseInt(parts[0]);
                min[0] = Integer.parseInt(parts[1]);
            } catch (Exception ignored) {
            }

            FrameLayout backdrop = new FrameLayout(activity);
            backdrop.setBackgroundColor(MonokaiTheme.withAlpha(0xFF000000, 175));
            backdrop.setClickable(true);

            LinearLayout card = createCard(activity, theme);
            card.setElevation(MonokaiTheme.dp(activity, 12f));
            FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER
            );
            int m = MonokaiTheme.dp(activity, 20f);
            cardLp.setMargins(m, m, m, m);

            card.addView(createText(activity, title, 16f, theme.textPrimary, true));
            card.addView(createSpacer(activity, 14f));

            final TextView hourDisplay = createText(
                    activity, String.format("%02d", hour[0]), 38f, theme.pink, true);
            hourDisplay.setGravity(Gravity.CENTER);
            final TextView minDisplay = createText(
                    activity, String.format("%02d", min[0]), 38f, theme.pink, true);
            minDisplay.setGravity(Gravity.CENTER);

            Runnable syncDisplays = () -> {
                hourDisplay.setText(String.format("%02d", hour[0]));
                minDisplay.setText(String.format("%02d", min[0]));
            };

            LinearLayout pickerRow = new LinearLayout(activity);
            pickerRow.setOrientation(LinearLayout.HORIZONTAL);
            pickerRow.setGravity(Gravity.CENTER);

            int arrowW = MonokaiTheme.dp(activity, 76f);

            // Coluna Hora (seta acima, número, seta abaixo)
            LinearLayout hourCol = new LinearLayout(activity);
            hourCol.setOrientation(LinearLayout.VERTICAL);
            hourCol.setGravity(Gravity.CENTER);
            hourCol.addView(createText(activity, "Hora", 12f, theme.textSecondary, true));
            hourCol.addView(createSpacer(activity, 6f));

            TextView hourUp = createOutlineButton(activity, theme, "▲", theme.textPrimary, v -> {
                hour[0] = (hour[0] + 1) % 24;
                syncDisplays.run();
            });
            hourUp.setTextSize(18f);
            hourCol.addView(hourUp, new LinearLayout.LayoutParams(arrowW, ViewGroup.LayoutParams.WRAP_CONTENT));

            hourDisplay.setPadding(0, MonokaiTheme.dp(activity, 8f), 0, MonokaiTheme.dp(activity, 8f));
            hourCol.addView(hourDisplay, new LinearLayout.LayoutParams(arrowW, ViewGroup.LayoutParams.WRAP_CONTENT));

            TextView hourDown = createOutlineButton(activity, theme, "▼", theme.textPrimary, v -> {
                hour[0] = (hour[0] + 23) % 24;
                syncDisplays.run();
            });
            hourDown.setTextSize(18f);
            hourCol.addView(hourDown, new LinearLayout.LayoutParams(arrowW, ViewGroup.LayoutParams.WRAP_CONTENT));

            // Separador ":"
            TextView colonTv = createText(activity, ":", 34f, theme.textSecondary, true);
            colonTv.setGravity(Gravity.CENTER);
            int colonPad = MonokaiTheme.dp(activity, 14f);
            colonTv.setPadding(colonPad, MonokaiTheme.dp(activity, 18f), colonPad, 0);

            // Coluna Minuto (seta acima, número, seta abaixo)
            LinearLayout minCol = new LinearLayout(activity);
            minCol.setOrientation(LinearLayout.VERTICAL);
            minCol.setGravity(Gravity.CENTER);
            minCol.addView(createText(activity, "Minuto", 12f, theme.textSecondary, true));
            minCol.addView(createSpacer(activity, 6f));

            TextView minUp = createOutlineButton(activity, theme, "▲", theme.textPrimary, v -> {
                min[0] = (min[0] + 1) % 60;
                syncDisplays.run();
            });
            minUp.setTextSize(18f);
            minCol.addView(minUp, new LinearLayout.LayoutParams(arrowW, ViewGroup.LayoutParams.WRAP_CONTENT));

            minDisplay.setPadding(0, MonokaiTheme.dp(activity, 8f), 0, MonokaiTheme.dp(activity, 8f));
            minCol.addView(minDisplay, new LinearLayout.LayoutParams(arrowW, ViewGroup.LayoutParams.WRAP_CONTENT));

            TextView minDown = createOutlineButton(activity, theme, "▼", theme.textPrimary, v -> {
                min[0] = (min[0] + 59) % 60;
                syncDisplays.run();
            });
            minDown.setTextSize(18f);
            minCol.addView(minDown, new LinearLayout.LayoutParams(arrowW, ViewGroup.LayoutParams.WRAP_CONTENT));

            pickerRow.addView(hourCol);
            pickerRow.addView(colonTv);
            pickerRow.addView(minCol);
            card.addView(pickerRow);
            card.addView(createSpacer(activity, 16f));

            // Presets rápidos
            LinearLayout presets = new LinearLayout(activity);
            presets.setOrientation(LinearLayout.HORIZONTAL);
            presets.setGravity(Gravity.CENTER);
            String[] quickTimes = {"08:00", "12:00", "21:00", "22:00"};
            for (String qt : quickTimes) {
                TextView chip = createOutlineButton(activity, theme, qt, theme.textSecondary, v -> {
                    String[] p = qt.split(":");
                    hour[0] = Integer.parseInt(p[0]);
                    min[0] = Integer.parseInt(p[1]);
                    syncDisplays.run();
                });
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                clp.setMargins(MonokaiTheme.dp(activity, 3f), 0, MonokaiTheme.dp(activity, 3f), 0);
                presets.addView(chip, clp);
            }
            card.addView(presets);
            card.addView(createSpacer(activity, 16f));

            LinearLayout actions = new LinearLayout(activity);
            actions.setOrientation(LinearLayout.HORIZONTAL);
            TextView cancelBtn = createOutlineButton(activity, theme, "Cancelar", theme.textSecondary,
                    v -> root.removeView(backdrop));
            TextView confirmBtn = createButton(activity, "Confirmar", theme.green, theme.textOnAccent, v -> {
                root.removeView(backdrop);
                callback.onTime(CycleHelper.formatTime(hour[0], min[0]));
            });
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            alp.setMargins(MonokaiTheme.dp(activity, 4f), 0, MonokaiTheme.dp(activity, 4f), 0);
            actions.addView(cancelBtn, alp);
            actions.addView(confirmBtn, alp);
            card.addView(actions);

            backdrop.addView(card, cardLp);
            root.addView(backdrop, new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
    }
    public static class MonokaiCalendarView extends LinearLayout {
        public enum Mode {
            SINGLE_DATE,
            PAUSE_WEEK,
            FORGOTTEN_DAYS
        }

        public interface OnSelectionChangedListener {
            void onSelectionChanged();
        }

        private final MonokaiTheme theme;
        private final Mode mode;
        private YearMonth currentMonth;
        private LocalDate selectedDate;
        private LocalDate pauseWeekStart;
        private LocalDate minForgottenDate;
        private LocalDate maxForgottenDate;
        private final Set<String> forgottenDates = new HashSet<>();
        private OnSelectionChangedListener listener;

        private TextView monthLabel;
        private LinearLayout gridContainer;

        public MonokaiCalendarView(Context context, MonokaiTheme theme, Mode mode) {
            super(context);
            this.theme = theme;
            this.mode = mode;
            this.currentMonth = YearMonth.now();
            this.selectedDate = LocalDate.now();
            setOrientation(LinearLayout.VERTICAL);
            setBackground(MonokaiTheme.roundRect(context, theme.surfaceElevated, theme.border, 1f, 12f));
            int p = MonokaiTheme.dp(context, 12f);
            setPadding(p, p, p, p);
            buildHeader();
            gridContainer = new LinearLayout(context);
            gridContainer.setOrientation(LinearLayout.VERTICAL);
            addView(gridContainer);
            renderGrid();
        }

        public void setOnSelectionChangedListener(OnSelectionChangedListener listener) {
            this.listener = listener;
        }

        public void setSelectedDate(LocalDate date) {
            if (date == null) return;
            this.selectedDate = date;
            this.currentMonth = YearMonth.from(date);
            renderGrid();
        }

        public LocalDate getSelectedDate() {
            return selectedDate;
        }

        public void setPauseWeekStart(LocalDate date) {
            if (date == null) return;
            this.pauseWeekStart = date;
            this.currentMonth = YearMonth.from(this.pauseWeekStart);
            renderGrid();
        }

        public LocalDate getPauseWeekStart() {
            return pauseWeekStart;
        }

        public void setForgottenRange(LocalDate startDate, Set<String> initialForgotten) {
            this.minForgottenDate = startDate;
            this.maxForgottenDate = LocalDate.now().minusDays(1);
            this.forgottenDates.clear();
            if (initialForgotten != null) {
                this.forgottenDates.addAll(initialForgotten);
            }
            if (startDate != null) {
                this.currentMonth = YearMonth.from(LocalDate.now());
            }
            renderGrid();
        }

        public Set<String> getForgottenDates() {
            return new HashSet<>(forgottenDates);
        }

        private void buildHeader() {
            Context ctx = getContext();
            LinearLayout header = new LinearLayout(ctx);
            header.setOrientation(LinearLayout.HORIZONTAL);
            header.setGravity(Gravity.CENTER_VERTICAL);

            TextView prev = MonokaiWidgets.createOutlineButton(ctx, theme, " < ", theme.textPrimary, v -> {
                currentMonth = currentMonth.minusMonths(1);
                renderGrid();
            });
            monthLabel = MonokaiWidgets.createText(ctx, "", 15f, theme.textPrimary, true);
            monthLabel.setGravity(Gravity.CENTER);
            monthLabel.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView next = MonokaiWidgets.createOutlineButton(ctx, theme, " > ", theme.textPrimary, v -> {
                currentMonth = currentMonth.plusMonths(1);
                renderGrid();
            });

            header.addView(prev);
            header.addView(monthLabel);
            header.addView(next);
            addView(header);
            addView(MonokaiWidgets.createSpacer(ctx, 10f));

            LinearLayout dowRow = new LinearLayout(ctx);
            dowRow.setOrientation(LinearLayout.HORIZONTAL);
            String[] dows = {"D", "S", "T", "Q", "Q", "S", "S"};
            for (String d : dows) {
                TextView tv = MonokaiWidgets.createText(ctx, d, 12f, theme.textSecondary, true);
                tv.setGravity(Gravity.CENTER);
                dowRow.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            }
            addView(dowRow);
            addView(MonokaiWidgets.createSpacer(ctx, 6f));
        }

        private void renderGrid() {
            Context ctx = getContext();
            String mName = currentMonth.getMonth().getDisplayName(TextStyle.FULL, new Locale("pt", "BR"));
            mName = mName.substring(0, 1).toUpperCase() + mName.substring(1);
            monthLabel.setText(mName + " " + currentMonth.getYear());

            gridContainer.removeAllViews();

            LocalDate firstOfMonth = currentMonth.atDay(1);
            int dayOfWeekSun0 = firstOfMonth.getDayOfWeek().getValue() % 7; // Sunday = 0
            int daysInMonth = currentMonth.lengthOfMonth();
            LocalDate today = LocalDate.now();

            int cellSize = MonokaiTheme.dp(ctx, 38f);
            int totalCells = dayOfWeekSun0 + daysInMonth;
            int rows = (totalCells + 6) / 7;

            for (int r = 0; r < rows; r++) {
                LinearLayout row = new LinearLayout(ctx);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rowLp.bottomMargin = MonokaiTheme.dp(ctx, 4f);

                for (int c = 0; c < 7; c++) {
                    int idx = r * 7 + c;
                    int dayNum = idx - dayOfWeekSun0 + 1;
                    if (dayNum < 1 || dayNum > daysInMonth) {
                        View empty = new View(ctx);
                        row.addView(empty, new LinearLayout.LayoutParams(0, cellSize, 1f));
                        continue;
                    }

                    LocalDate cellDate = currentMonth.atDay(dayNum);
                    String iso = cellDate.format(CycleHelper.DATE_FMT);

                    TextView cell = new TextView(ctx);
                    cell.setText(String.valueOf(dayNum));
                    cell.setTextSize(13f);
                    cell.setGravity(Gravity.CENTER);

                    boolean isSelected = false;
                    boolean isDisabled = false;
                    int fillColor = 0;
                    int strokeColor = 0;
                    int textColor = theme.textPrimary;

                    if (mode == Mode.SINGLE_DATE) {
                        isSelected = cellDate.equals(selectedDate);
                        if (isSelected) {
                            fillColor = theme.green;
                            textColor = theme.textOnAccent;
                            cell.setTypeface(Typeface.DEFAULT_BOLD);
                        } else if (cellDate.equals(today)) {
                            strokeColor = theme.border;
                            textColor = theme.textPrimary;
                        }
                    } else if (mode == Mode.PAUSE_WEEK) {
                        if (pauseWeekStart != null) {
                            LocalDate pauseEnd = pauseWeekStart.plusDays(6);
                            isSelected = !cellDate.isBefore(pauseWeekStart) && !cellDate.isAfter(pauseEnd);
                        }
                        if (isSelected) {
                            boolean isFirst = cellDate.equals(pauseWeekStart);
                            fillColor = isFirst ? theme.pink : MonokaiTheme.withAlpha(theme.pink, 55);
                            textColor = isFirst ? theme.textOnAccent : theme.textPrimary;
                            cell.setTypeface(Typeface.DEFAULT_BOLD);
                        } else if (cellDate.equals(today)) {
                            strokeColor = theme.border;
                        }
                    } else if (mode == Mode.FORGOTTEN_DAYS) {
                        if (minForgottenDate != null && cellDate.isBefore(minForgottenDate)) {
                            isDisabled = true;
                        }
                        if (maxForgottenDate != null && cellDate.isAfter(maxForgottenDate)) {
                            isDisabled = true;
                        }
                        if (isDisabled) {
                            textColor = MonokaiTheme.withAlpha(theme.textSecondary, 90);
                        } else if (forgottenDates.contains(iso)) {
                            fillColor = theme.pink;
                            textColor = theme.textOnAccent;
                            cell.setTypeface(Typeface.DEFAULT_BOLD);
                        } else {
                            fillColor = MonokaiTheme.withAlpha(theme.green, 30);
                            strokeColor = MonokaiTheme.withAlpha(theme.green, 95);
                            textColor = theme.textPrimary;
                        }
                    }

                    cell.setTextColor(textColor);
                    if (fillColor != 0 || strokeColor != 0) {
                        cell.setBackground(MonokaiTheme.roundRect(ctx, fillColor, strokeColor, strokeColor != 0 ? 1.2f : 0f, 8f));
                    }

                    if (!isDisabled) {
                        cell.setClickable(true);
                        cell.setOnClickListener(v -> {
                            if (mode == Mode.SINGLE_DATE) {
                                selectedDate = cellDate;
                            } else if (mode == Mode.PAUSE_WEEK) {
                                pauseWeekStart = cellDate;
                            } else if (mode == Mode.FORGOTTEN_DAYS) {
                                if (forgottenDates.contains(iso)) {
                                    forgottenDates.remove(iso);
                                } else {
                                    forgottenDates.add(iso);
                                }
                            }
                            renderGrid();
                            if (listener != null) listener.onSelectionChanged();
                        });
                    }

                    LinearLayout.LayoutParams cellLp = new LinearLayout.LayoutParams(0, cellSize, 1f);
                    cellLp.setMargins(MonokaiTheme.dp(ctx, 2f), 0, MonokaiTheme.dp(ctx, 2f), 0);
                    row.addView(cell, cellLp);
                }
                gridContainer.addView(row, rowLp);
            }
        }
    }
    public static class AlarmActivity extends Activity {
        private MonokaiTheme theme;
        private CicloConfig cfg;
        private LinearLayout rootContainer;
        private LinearLayout mathContainer;
        private TextView mathFeedback;
        private int correctAnswer;
        private final Random random = new Random();

        @Override
        protected void onCreate(Bundle savedInstanceState) {
            super.onCreate(savedInstanceState);
            setShowWhenLocked(true);
            setTurnScreenOn(true);
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

            cfg = CicloStorage.load(this);
            theme = MonokaiTheme.of(cfg.darkTheme);
            buildUi();
        }

        private void buildUi() {
            ScrollView scroll = new ScrollView(this);
            scroll.setFillViewport(true);

            rootContainer = new LinearLayout(this);
            rootContainer.setOrientation(LinearLayout.VERTICAL);
            rootContainer.setGravity(Gravity.CENTER_HORIZONTAL);
            int p = MonokaiTheme.dp(this, 24f);
            rootContainer.setPadding(p, p, p, p);

            scroll.addView(rootContainer);
            setContentView(scroll);
            MonokaiTheme.setupWindow(this, scroll, cfg.darkTheme);

            rootContainer.addView(MonokaiWidgets.createSpacer(this, 24f));

            MonokaiIconView bell = new MonokaiIconView(this, MonokaiIconView.Icon.BELL, theme.pink);
            int iconSize = MonokaiTheme.dp(this, 68f);
            rootContainer.addView(bell, new LinearLayout.LayoutParams(iconSize, iconSize));
            rootContainer.addView(MonokaiWidgets.createSpacer(this, 16f));

            String nowStr = LocalTime.now().format(CycleHelper.TIME_FMT);
            TextView clockTv = MonokaiWidgets.createText(this, nowStr, 48f, theme.textPrimary, true);
            clockTv.setGravity(Gravity.CENTER);
            rootContainer.addView(clockTv);

            TextView titleTv = MonokaiWidgets.createText(this, "Hora do Ciclo 21", 22f, theme.textPrimary, true);
            titleTv.setGravity(Gravity.CENTER);
            rootContainer.addView(titleTv);
            rootContainer.addView(MonokaiWidgets.createSpacer(this, 8f));

            String sub = cfg.snoozeCount >= 3
                    ? "Você já adiou " + cfg.snoozeCount + "x. Para adiar novamente, resolva o cálculo abaixo ou confirme que já tomou."
                    : (cfg.snoozeCount > 0
                    ? "Adiamento " + cfg.snoozeCount + " de 3 • Lembrete de 10 minutos"
                    : "Confirme se você já tomou o anticoncepcional hoje");
            TextView subTv = MonokaiWidgets.createText(this, sub, 14f, theme.textSecondary, false);
            subTv.setGravity(Gravity.CENTER);
            rootContainer.addView(subTv);

            rootContainer.addView(MonokaiWidgets.createSpacer(this, 32f));

            // Botão 1: Sim, já tomei
            TextView yesBtn = MonokaiWidgets.createButton(
                    this,
                    "Sim, já tomei o anticoncepcional",
                    theme.green,
                    theme.textOnAccent,
                    v -> {
                        AlarmScheduler.markTakenToday(this);
                        finish();
                    }
            );
            LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            btnLp.bottomMargin = MonokaiTheme.dp(this, 14f);
            rootContainer.addView(yesBtn, btnLp);

            // Botão 2: Não, vou tomar daqui a pouco
            TextView noBtn = MonokaiWidgets.createOutlineButton(
                    this,
                    theme,
                    "Não, vou tomar daqui a pouco (10 min)",
                    theme.textPrimary,
                    v -> {
                        if (cfg.snoozeCount >= 3) {
                            showMathChallenge();
                        } else {
                            AlarmScheduler.snooze10Minutes(this);
                            finish();
                        }
                    }
            );
            rootContainer.addView(noBtn, btnLp);

            mathContainer = MonokaiWidgets.createCard(this, theme);
            mathContainer.setVisibility(View.GONE);
            LinearLayout.LayoutParams mathLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            mathLp.topMargin = MonokaiTheme.dp(this, 12f);
            rootContainer.addView(mathContainer, mathLp);
        }

        private void showMathChallenge() {
            mathContainer.setVisibility(View.VISIBLE);
            mathContainer.removeAllViews();

            TextView header = MonokaiWidgets.createText(
                    this, "Desafio para silenciar por 10 min", 15f, theme.textPrimary, true);
            mathContainer.addView(header);
            mathContainer.addView(MonokaiWidgets.createSpacer(this, 10f));

            boolean isAdd = random.nextBoolean();
            int a = 10 + random.nextInt(35);
            int b = 4 + random.nextInt(25);
            if (!isAdd && b > a) {
                int tmp = a;
                a = b;
                b = tmp;
            }
            correctAnswer = isAdd ? (a + b) : (a - b);
            String expr = a + (isAdd ? " + " : " - ") + b + " = ?";

            TextView exprTv = MonokaiWidgets.createText(this, expr, 28f, theme.pink, true);
            exprTv.setGravity(Gravity.CENTER);
            mathContainer.addView(exprTv);
            mathContainer.addView(MonokaiWidgets.createSpacer(this, 12f));

            mathFeedback = MonokaiWidgets.createText(this, "", 13f, theme.pink, true);
            mathFeedback.setGravity(Gravity.CENTER);
            mathFeedback.setVisibility(View.GONE);
            mathContainer.addView(mathFeedback);

            List<Integer> options = new ArrayList<>();
            options.add(correctAnswer);
            while (options.size() < 4) {
                int delta = random.nextInt(11) - 5;
                if (delta == 0) delta = 3;
                int candidate = Math.max(0, correctAnswer + delta);
                if (!options.contains(candidate)) {
                    options.add(candidate);
                }
            }
            Collections.shuffle(options, random);

            for (int i = 0; i < options.size(); i += 2) {
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                for (int j = 0; j < 2; j++) {
                    final int val = options.get(i + j);
                    TextView optBtn = MonokaiWidgets.createOutlineButton(
                            this, theme, String.valueOf(val), theme.textPrimary, v -> {
                                if (val == correctAnswer) {
                                    AlarmScheduler.snooze10Minutes(this);
                                    finish();
                                } else {
                                    showMathChallenge();
                                    mathFeedback.setText("Resposta incorreta! Tente outro cálculo.");
                                    mathFeedback.setVisibility(View.VISIBLE);
                                }
                            });
                    optBtn.setTextSize(17f);
                    optBtn.setTypeface(Typeface.DEFAULT_BOLD);
                    LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(
                            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                    olp.setMargins(MonokaiTheme.dp(this, 4f), MonokaiTheme.dp(this, 4f),
                            MonokaiTheme.dp(this, 4f), MonokaiTheme.dp(this, 4f));
                    row.addView(optBtn, olp);
                }
                mathContainer.addView(row);
            }
        }
    }
    public static class SetupActivity extends Activity {
        private static final int STEP_PERMISSIONS = 0;
        private static final int STEP_MODE = 1;
        private static final int STEP_PAUSE_WEEK = 2;
        private static final int STEP_START_TYPE = 3;
        private static final int STEP_START_DATE = 4;
        private static final int STEP_FORGOTTEN_DAYS = 5;
        private static final int STEP_TODAY_STATUS = 6;
        private static final int STEP_USUAL_TIME = 7;

        private MonokaiTheme theme;
        private CicloConfig cfg;
        private int currentStep = STEP_PERMISSIONS;
        private boolean midCycleMode = false;

        private LocalDate chosenStartDate = LocalDate.now();
        private LocalDate chosenPauseWeekStart = LocalDate.now().plusDays(21);
        private Set<String> chosenForgotten = new HashSet<>();
        private boolean tookToday = false;
        private String plannedTodayTime = "21:00";
        private boolean lateToday = false;
        private String usualTime = "21:00";

        private LinearLayout contentContainer;
        private TextView stepBadge;

        @Override
        protected void onCreate(Bundle savedInstanceState) {
            super.onCreate(savedInstanceState);
            cfg = CicloStorage.load(this);
            theme = MonokaiTheme.of(cfg.darkTheme);
            if (!cfg.usualTime.isEmpty()) {
                usualTime = cfg.usualTime;
                plannedTodayTime = cfg.usualTime;
            }
            renderScreen();
        }

        @Override
        protected void onResume() {
            super.onResume();
            if (currentStep == STEP_PERMISSIONS) {
                renderStep();
            }
        }

        private void renderScreen() {
            ScrollView scroll = new ScrollView(this);
            scroll.setFillViewport(true);

            LinearLayout root = new LinearLayout(this);
            root.setOrientation(LinearLayout.VERTICAL);
            int p = MonokaiTheme.dp(this, 20f);
            root.setPadding(p, p, p, p);

            LinearLayout header = new LinearLayout(this);
            header.setOrientation(LinearLayout.HORIZONTAL);
            header.setGravity(Gravity.CENTER_VERTICAL);
            TextView title = MonokaiWidgets.createText(this, "Configurar Ciclo 21", 22f, theme.textPrimary, true);
            title.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            stepBadge = MonokaiWidgets.createBadge(this, "Passo 1", theme.textSecondary);
            header.addView(title);
            header.addView(stepBadge);
            root.addView(header);
            root.addView(MonokaiWidgets.createSpacer(this, 16f));

            contentContainer = new LinearLayout(this);
            contentContainer.setOrientation(LinearLayout.VERTICAL);
            root.addView(contentContainer);

            scroll.addView(root);
            setContentView(scroll);
            MonokaiTheme.setupWindow(this, scroll, cfg.darkTheme);

            renderStep();
        }

        private void renderStep() {
            contentContainer.removeAllViews();
            switch (currentStep) {
                case STEP_PERMISSIONS:
                    stepBadge.setText("Permissões");
                    renderPermissionsStep();
                    break;
                case STEP_MODE:
                    stepBadge.setText("Modo de uso");
                    renderModeStep();
                    break;
                case STEP_PAUSE_WEEK:
                    stepBadge.setText("Semana de pausa");
                    renderPauseWeekStep();
                    break;
                case STEP_START_TYPE:
                    stepBadge.setText("Início");
                    renderStartTypeStep();
                    break;
                case STEP_START_DATE:
                    stepBadge.setText("Data de início");
                    renderStartDateStep();
                    break;
                case STEP_FORGOTTEN_DAYS:
                    stepBadge.setText("Dias esquecidos");
                    renderForgottenDaysStep();
                    break;
                case STEP_TODAY_STATUS:
                    stepBadge.setText("Hoje");
                    renderTodayStatusStep();
                    break;
                case STEP_USUAL_TIME:
                    stepBadge.setText("Horário");
                    renderUsualTimeStep();
                    break;
            }
        }

        private void renderPermissionsStep() {
            LinearLayout card = MonokaiWidgets.createCard(this, theme);
            card.addView(MonokaiWidgets.createText(this, "Garantias de Alarme em Segundo Plano", 16f, theme.textPrimary, true));
            card.addView(MonokaiWidgets.createSpacer(this, 6f));
            card.addView(MonokaiWidgets.createText(this,
                    "Para o alarme tocar no horário exato mesmo com a tela bloqueada, ative as permissões abaixo:",
                    13f, theme.textSecondary, false));
            card.addView(MonokaiWidgets.createSpacer(this, 14f));

            addPermRow(card, "Desativar otimização de bateria",
                    PermissionHelper.isIgnoringBatteryOptimizations(this),
                    () -> PermissionHelper.requestIgnoreBatteryOptimizations(this));
            addPermRow(card, "Notificações",
                    PermissionHelper.hasNotificationPermission(this),
                    () -> PermissionHelper.requestNotificationPermission(this));
            addPermRow(card, "Alarmes e lembretes exatos",
                    PermissionHelper.canScheduleExactAlarms(this),
                    () -> PermissionHelper.requestExactAlarmPermission(this));
            addPermRow(card, "Tela cheia na tela de bloqueio",
                    PermissionHelper.canUseFullScreenIntent(this),
                    () -> PermissionHelper.requestFullScreenIntentPermission(this));

            contentContainer.addView(card);
            contentContainer.addView(MonokaiWidgets.createSpacer(this, 18f));

            contentContainer.addView(MonokaiWidgets.createButton(
                    this, "Continuar", theme.green, theme.textOnAccent, v -> {
                        currentStep = STEP_MODE;
                        renderStep();
                    }));
        }

        private void addPermRow(LinearLayout parent, String label, boolean granted, Runnable action) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.bottomMargin = MonokaiTheme.dp(this, 10f);

            TextView tv = MonokaiWidgets.createText(this, label, 14f, theme.textPrimary, false);
            tv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(tv);

            if (granted) {
                row.addView(MonokaiWidgets.createBadge(this, "OK", theme.green));
            } else {
                row.addView(MonokaiWidgets.createOutlineButton(this, theme, "Ativar", theme.orange, v -> action.run()));
            }
            parent.addView(row, rlp);
        }

        private void renderModeStep() {
            LinearLayout card = MonokaiWidgets.createCard(this, theme);
            card.addView(MonokaiWidgets.createText(this, "Como você vai usar o Ciclo 21?", 17f, theme.textPrimary, true));
            card.addView(MonokaiWidgets.createSpacer(this, 8f));
            card.addView(MonokaiWidgets.createText(this,
                    "Escolha se deseja fazer a pausa de 7 dias após 21 comprimidos ou tomar continuamente sem pausas.",
                    13f, theme.textSecondary, false));
            card.addView(MonokaiWidgets.createSpacer(this, 16f));

            TextView pauseBtn = MonokaiWidgets.createButton(
                    this, "Uso com pausas (21 dias + 7 dias de pausa)", theme.pink, theme.textOnAccent, v -> {
                        cfg.continuousMode = false;
                        currentStep = STEP_PAUSE_WEEK;
                        renderStep();
                    });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = MonokaiTheme.dp(this, 12f);
            card.addView(pauseBtn, lp);

            TextView contBtn = MonokaiWidgets.createOutlineButton(
                    this, theme, "Uso contínuo (sem pausas)", theme.textPrimary, v -> {
                        cfg.continuousMode = true;
                        cfg.pauseWeekStartDate = "";
                        currentStep = STEP_START_TYPE;
                        renderStep();
                    });
            card.addView(contBtn, lp);

            contentContainer.addView(card);
            addBackButton(STEP_PERMISSIONS);
        }

        private void renderPauseWeekStep() {
            LinearLayout card = MonokaiWidgets.createCard(this, theme);
            card.addView(MonokaiWidgets.createText(this, "Quando será feita a pausa?", 17f, theme.textPrimary, true));
            card.addView(MonokaiWidgets.createSpacer(this, 6f));
            card.addView(MonokaiWidgets.createText(this,
                    "Selecione o primeiro dia da pausa no calendário; os 7 dias da semana de pausa serão preenchidos automaticamente.",
                    13f, theme.textSecondary, false));
            card.addView(MonokaiWidgets.createSpacer(this, 12f));

            MonokaiCalendarView cal = new MonokaiCalendarView(this, theme, MonokaiCalendarView.Mode.PAUSE_WEEK);
            cal.setPauseWeekStart(chosenPauseWeekStart);
            TextView info = MonokaiWidgets.createText(this, "", 13f, theme.pink, true);
            Runnable updateInfo = () -> {
                LocalDate ps = cal.getPauseWeekStart();
                if (ps != null) {
                    chosenPauseWeekStart = ps;
                    info.setText("Pausa de 7 dias: " + ps.format(CycleHelper.BR_DATE_FMT)
                            + " até " + ps.plusDays(6).format(CycleHelper.BR_DATE_FMT));
                }
            };
            updateInfo.run();
            cal.setOnSelectionChangedListener(updateInfo::run);

            card.addView(cal);
            card.addView(MonokaiWidgets.createSpacer(this, 10f));
            card.addView(info);
            contentContainer.addView(card);
            contentContainer.addView(MonokaiWidgets.createSpacer(this, 16f));

            contentContainer.addView(MonokaiWidgets.createButton(
                    this, "Confirmar semana de pausa", theme.green, theme.textOnAccent, v -> {
                        currentStep = STEP_START_TYPE;
                        renderStep();
                    }));
            addBackButton(STEP_MODE);
        }

        private void renderStartTypeStep() {
            LinearLayout card = MonokaiWidgets.createCard(this, theme);
            card.addView(MonokaiWidgets.createText(this, "Você já está tomando ou vai começar?", 17f, theme.textPrimary, true));
            card.addView(MonokaiWidgets.createSpacer(this, 8f));
            card.addView(MonokaiWidgets.createText(this,
                    "Se você já estiver no meio da cartela, poderemos registrar os dias anteriores e se houve algum esquecimento.",
                    13f, theme.textSecondary, false));
            card.addView(MonokaiWidgets.createSpacer(this, 16f));

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = MonokaiTheme.dp(this, 12f);

            card.addView(MonokaiWidgets.createButton(
                    this, "Vou iniciar / estou iniciando hoje", theme.green, theme.textOnAccent, v -> {
                        midCycleMode = false;
                        chosenStartDate = LocalDate.now();
                        currentStep = STEP_START_DATE;
                        renderStep();
                    }), lp);

            card.addView(MonokaiWidgets.createOutlineButton(
                    this, theme, "Já estou no meio do uso do anticoncepcional", theme.textPrimary, v -> {
                        midCycleMode = true;
                        chosenStartDate = LocalDate.now().minusDays(7);
                        currentStep = STEP_START_DATE;
                        renderStep();
                    }), lp);

            contentContainer.addView(card);
            addBackButton(cfg.continuousMode ? STEP_MODE : STEP_PAUSE_WEEK);
        }

        private void renderStartDateStep() {
            LinearLayout card = MonokaiWidgets.createCard(this, theme);
            String title = midCycleMode
                    ? "Em que dia você começou a tomar?"
                    : "Em que dia você iniciou/vai iniciar?";
            card.addView(MonokaiWidgets.createText(this, title, 17f, theme.textPrimary, true));
            card.addView(MonokaiWidgets.createSpacer(this, 12f));

            MonokaiCalendarView cal = new MonokaiCalendarView(this, theme, MonokaiCalendarView.Mode.SINGLE_DATE);
            cal.setSelectedDate(chosenStartDate);
            TextView selTv = MonokaiWidgets.createText(
                    this, "Selecionado: " + chosenStartDate.format(CycleHelper.BR_DATE_FMT), 13f, theme.green, true);
            cal.setOnSelectionChangedListener(() -> {
                chosenStartDate = cal.getSelectedDate();
                selTv.setText("Selecionado: " + chosenStartDate.format(CycleHelper.BR_DATE_FMT));
            });

            card.addView(cal);
            card.addView(MonokaiWidgets.createSpacer(this, 10f));
            card.addView(selTv);
            contentContainer.addView(card);
            contentContainer.addView(MonokaiWidgets.createSpacer(this, 16f));

            contentContainer.addView(MonokaiWidgets.createButton(
                    this, "Próximo", theme.green, theme.textOnAccent, v -> {
                        if (midCycleMode && chosenStartDate.isBefore(LocalDate.now())) {
                            currentStep = STEP_FORGOTTEN_DAYS;
                        } else if (midCycleMode) {
                            currentStep = STEP_TODAY_STATUS;
                        } else {
                            currentStep = STEP_USUAL_TIME;
                        }
                        renderStep();
                    }));
            addBackButton(STEP_START_TYPE);
        }

        private void renderForgottenDaysStep() {
            LinearLayout card = MonokaiWidgets.createCard(this, theme);
            card.addView(MonokaiWidgets.createText(this, "Esqueceu algum dia desde o início?", 17f, theme.textPrimary, true));
            card.addView(MonokaiWidgets.createSpacer(this, 6f));
            card.addView(MonokaiWidgets.createText(this,
                    "Toque nos dias em que você esqueceu de tomar (verde = tomado, rosa = esquecido). Se não esqueceu nenhum, apenas avance.",
                    13f, theme.textSecondary, false));
            card.addView(MonokaiWidgets.createSpacer(this, 12f));

            MonokaiCalendarView cal = new MonokaiCalendarView(this, theme, MonokaiCalendarView.Mode.FORGOTTEN_DAYS);
            cal.setForgottenRange(chosenStartDate, chosenForgotten);
            TextView countTv = MonokaiWidgets.createText(
                    this, "Dias esquecidos: " + chosenForgotten.size(), 13f, theme.pink, true);
            cal.setOnSelectionChangedListener(() -> {
                chosenForgotten = cal.getForgottenDates();
                countTv.setText("Dias esquecidos: " + chosenForgotten.size());
            });

            card.addView(cal);
            card.addView(MonokaiWidgets.createSpacer(this, 10f));
            card.addView(countTv);
            contentContainer.addView(card);
            contentContainer.addView(MonokaiWidgets.createSpacer(this, 16f));

            contentContainer.addView(MonokaiWidgets.createButton(
                    this, "Próximo", theme.green, theme.textOnAccent, v -> {
                        currentStep = STEP_TODAY_STATUS;
                        renderStep();
                    }));
            addBackButton(STEP_START_DATE);
        }

        private void renderTodayStatusStep() {
            LinearLayout card = MonokaiWidgets.createCard(this, theme);
            card.addView(MonokaiWidgets.createText(this, "Sobre hoje (" + LocalDate.now().format(CycleHelper.BR_DATE_FMT) + ")",
                    17f, theme.textPrimary, true));
            card.addView(MonokaiWidgets.createSpacer(this, 6f));
            card.addView(MonokaiWidgets.createText(this,
                    "Hoje você já tomou o anticoncepcional ou ainda vai tomar?",
                    14f, theme.textSecondary, false));
            card.addView(MonokaiWidgets.createSpacer(this, 16f));

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = MonokaiTheme.dp(this, 12f);

            card.addView(MonokaiWidgets.createButton(
                    this, "Já tomei hoje", theme.green, theme.textOnAccent, v -> {
                        tookToday = true;
                        lateToday = false;
                        currentStep = STEP_USUAL_TIME;
                        renderStep();
                    }), lp);

            card.addView(MonokaiWidgets.createOutlineButton(
                    this, theme, "Ainda vou tomar hoje", theme.textPrimary, v -> {
                        tookToday = false;
                        MonokaiWidgets.showTimePickerModal(
                                this, theme, "Que horas você planeja tomar hoje?", plannedTodayTime, hhmm -> {
                                    plannedTodayTime = hhmm;
                                    askIfLateToday();
                                });
                    }), lp);

            contentContainer.addView(card);
            addBackButton(midCycleMode && chosenStartDate.isBefore(LocalDate.now())
                    ? STEP_FORGOTTEN_DAYS : STEP_START_DATE);
        }

        private void askIfLateToday() {
            contentContainer.removeAllViews();
            LinearLayout card = MonokaiWidgets.createCard(this, theme);
            card.addView(MonokaiWidgets.createText(this, "Horário planejado hoje: " + plannedTodayTime,
                    17f, theme.textPrimary, true));
            card.addView(MonokaiWidgets.createSpacer(this, 8f));
            card.addView(MonokaiWidgets.createText(this,
                    "Esse horário é o que você costuma tomar todo dia, ou você já está atrasada hoje?",
                    14f, theme.textSecondary, false));
            card.addView(MonokaiWidgets.createSpacer(this, 16f));

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = MonokaiTheme.dp(this, 12f);

            card.addView(MonokaiWidgets.createButton(
                    this, "É o horário que costumo tomar", theme.green, theme.textOnAccent, v -> {
                        lateToday = false;
                        usualTime = plannedTodayTime;
                        finishSetupAndSave();
                    }), lp);

            card.addView(MonokaiWidgets.createOutlineButton(
                    this, theme, "Já estou atrasada hoje", theme.orange, v -> {
                        lateToday = true;
                        MonokaiWidgets.showTimePickerModal(
                                this, theme, "Qual horário você deveria ter tomado?", usualTime, hhmm -> {
                                    usualTime = hhmm;
                                    finishSetupAndSave();
                                });
                    }), lp);

            contentContainer.addView(card);
            addBackButton(STEP_TODAY_STATUS);
        }

        private void renderUsualTimeStep() {
            LinearLayout card = MonokaiWidgets.createCard(this, theme);
            card.addView(MonokaiWidgets.createText(this, "Horário do lembrete diário", 17f, theme.textPrimary, true));
            card.addView(MonokaiWidgets.createSpacer(this, 8f));
            card.addView(MonokaiWidgets.createText(this,
                    "Defina o horário em que o alarme do Ciclo 21 deve tocar todos os dias.",
                    13f, theme.textSecondary, false));
            card.addView(MonokaiWidgets.createSpacer(this, 16f));

            TextView timeBtn = MonokaiWidgets.createOutlineButton(
                    this, theme, "Horário selecionado: " + usualTime + " (toque para alterar)", theme.textPrimary, null);
            timeBtn.setOnClickListener(v -> MonokaiWidgets.showTimePickerModal(
                    this, theme, "Horário do alarme", usualTime, hhmm -> {
                        usualTime = hhmm;
                        timeBtn.setText("Horário selecionado: " + usualTime + " (toque para alterar)");
                    }));
            card.addView(timeBtn);
            card.addView(MonokaiWidgets.createSpacer(this, 18f));

            card.addView(MonokaiWidgets.createButton(
                    this, "Concluir configuração", theme.green, theme.textOnAccent, v -> finishSetupAndSave()));

            contentContainer.addView(card);
            addBackButton(midCycleMode ? STEP_TODAY_STATUS : STEP_START_DATE);
        }

        private void addBackButton(int targetStep) {
            contentContainer.addView(MonokaiWidgets.createSpacer(this, 12f));
            contentContainer.addView(MonokaiWidgets.createOutlineButton(
                    this, theme, "Voltar", theme.textSecondary, v -> {
                        currentStep = targetStep;
                        renderStep();
                    }));
        }

        private void finishSetupAndSave() {
            cfg.setupCompleted = true;
            cfg.startDate = chosenStartDate.format(CycleHelper.DATE_FMT);
            if (!cfg.continuousMode) {
                cfg.pauseWeekStartDate = chosenPauseWeekStart.format(CycleHelper.DATE_FMT);
            } else {
                cfg.pauseWeekStartDate = "";
            }
            cfg.usualTime = usualTime;
            cfg.snoozeCount = 0;
            cfg.snoozeUntilMillis = 0L;

            String todayStr = LocalDate.now().format(CycleHelper.DATE_FMT);
            if (midCycleMode) {
                CycleHelper.populatePastHistoryFromSetup(cfg, chosenStartDate, chosenForgotten);
                if (tookToday) {
                    String nowHHmm = LocalTime.now().format(CycleHelper.TIME_FMT);
                    int delay = CycleHelper.computeDelayMinutes(usualTime, nowHHmm);
                    cfg.upsertEntry(new PillLogEntry(
                            todayStr, PillLogEntry.STATUS_TAKEN, usualTime, nowHHmm, delay));
                    cfg.todayOverrideDate = "";
                    cfg.todayOverrideTime = "";
                } else if (lateToday) {
                    cfg.todayOverrideDate = todayStr;
                    cfg.todayOverrideTime = plannedTodayTime;
                } else {
                    cfg.todayOverrideDate = "";
                    cfg.todayOverrideTime = "";
                }
            } else {
                cfg.todayOverrideDate = "";
                cfg.todayOverrideTime = "";
            }

            CicloStorage.save(this, cfg);
            AlarmScheduler.scheduleNextAlarm(this);

            Intent intent = new Intent(this, MainActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
            finish();
        }
    }
    public static class MainActivity extends Activity {
        private CicloConfig cfg;
        private MonokaiTheme theme;
        private LinearLayout listContainer;

        @Override
        protected void onCreate(Bundle savedInstanceState) {
            super.onCreate(savedInstanceState);
        }

        @Override
        protected void onResume() {
            super.onResume();
            cfg = CicloStorage.load(this);
            if (!cfg.setupCompleted) {
                startActivity(new Intent(this, SetupActivity.class));
                finish();
                return;
            }
            theme = MonokaiTheme.of(cfg.darkTheme);
            buildUi();
        }

        private void buildUi() {
            ScrollView scroll = new ScrollView(this);
            scroll.setFillViewport(true);

            LinearLayout root = new LinearLayout(this);
            root.setOrientation(LinearLayout.VERTICAL);
            int p = MonokaiTheme.dp(this, 18f);
            root.setPadding(p, p, p, p);

            // Top Bar com ícone de Configurações no canto superior direito
            LinearLayout topBar = new LinearLayout(this);
            topBar.setOrientation(LinearLayout.HORIZONTAL);
            topBar.setGravity(Gravity.CENTER_VERTICAL);

            MonokaiIconView pillIcon = new MonokaiIconView(this, MonokaiIconView.Icon.PILL, theme.pink);
            int iconSize = MonokaiTheme.dp(this, 28f);
            topBar.addView(pillIcon, new LinearLayout.LayoutParams(iconSize, iconSize));

            LinearLayout titleCol = new LinearLayout(this);
            titleCol.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            tlp.leftMargin = MonokaiTheme.dp(this, 10f);
            titleCol.addView(MonokaiWidgets.createText(this, "Ciclo 21", 21f, theme.textPrimary, true));
            String statusLabel = CycleHelper.getCycleStatusLabel(cfg, LocalDate.now());
            titleCol.addView(MonokaiWidgets.createText(this, statusLabel, 12f, theme.textSecondary, true));
            topBar.addView(titleCol, tlp);

            MonokaiIconView gearBtn = new MonokaiIconView(this, MonokaiIconView.Icon.GEAR, theme.textPrimary);
            int gearBox = MonokaiTheme.dp(this, 42f);
            int gearPad = MonokaiTheme.dp(this, 8f);
            gearBtn.setPadding(gearPad, gearPad, gearPad, gearPad);
            gearBtn.setBackground(MonokaiTheme.rippleRoundRect(this, theme.surface, theme.border, 1f, 12f));
            gearBtn.setClickable(true);
            gearBtn.setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)));
            topBar.addView(gearBtn, new LinearLayout.LayoutParams(gearBox, gearBox));

            root.addView(topBar);
            root.addView(MonokaiWidgets.createSpacer(this, 14f));

            // Banner de permissões / otimização de bateria se algo estiver pendente
            if (!PermissionHelper.allCriticalGranted(this)) {
                LinearLayout warnCard = MonokaiWidgets.createCard(this, theme);
                warnCard.setBackground(MonokaiTheme.roundRect(
                        this, MonokaiTheme.withAlpha(theme.orange, 26), theme.orange, 1.2f, 14f));
                warnCard.addView(MonokaiWidgets.createText(
                        this, "Atenção às permissões do alarme", 15f, theme.orange, true));
                warnCard.addView(MonokaiWidgets.createSpacer(this, 4f));
                warnCard.addView(MonokaiWidgets.createText(
                        this,
                        "Otimização de bateria, notificações ou alarme exato precisam estar liberados para garantir o toque em segundo plano.",
                        13f, theme.textPrimary, false));
                warnCard.addView(MonokaiWidgets.createSpacer(this, 10f));
                warnCard.addView(MonokaiWidgets.createOutlineButton(
                        this, theme, "Verificar em Configurações", theme.orange,
                        v -> startActivity(new Intent(this, SettingsActivity.class))));
                root.addView(warnCard);
                root.addView(MonokaiWidgets.createSpacer(this, 14f));
            }

            // Card de Status de Hoje e Próximo Alarme
            LinearLayout todayCard = MonokaiWidgets.createCard(this, theme);
            LocalDate today = LocalDate.now();
            String todayStr = today.format(CycleHelper.DATE_FMT);
            PillLogEntry todayEntry = cfg.findEntryForDate(todayStr);
            boolean isPauseToday = CycleHelper.isPauseDay(cfg, today);

            todayCard.addView(MonokaiWidgets.createText(this, "Resumo de Hoje", 15f, theme.textPrimary, true));
            todayCard.addView(MonokaiWidgets.createSpacer(this, 8f));

            if (isPauseToday) {
                todayCard.addView(MonokaiWidgets.createText(
                        this, "Semana de pausa — nenhum comprimido hoje.", 14f, theme.textSecondary, true));
            } else if (todayEntry != null && PillLogEntry.STATUS_TAKEN.equals(todayEntry.status)) {
                todayCard.addView(MonokaiWidgets.createText(
                        this, "Dose de hoje tomada às " + todayEntry.takenTime, 16f, theme.green, true));
                if (todayEntry.delayMinutes > 0) {
                    todayCard.addView(MonokaiWidgets.createSpacer(this, 4f));
                    todayCard.addView(MonokaiWidgets.createText(
                            this, CycleHelper.formatDelay(todayEntry.delayMinutes)
                                    + " (previsto " + todayEntry.expectedTime + ")",
                            13f, theme.orange, false));
                }
            } else {
                LocalDateTime next = CycleHelper.getNextAlarmDateTime(cfg, LocalDateTime.now());
                String nextLabel = next != null
                        ? next.toLocalDate().format(CycleHelper.BR_DATE_FMT) + " às " + next.toLocalTime().format(CycleHelper.TIME_FMT)
                        : "Não agendado";
                todayCard.addView(MonokaiWidgets.createText(
                        this, "Próximo alarme: " + nextLabel, 15f, theme.textPrimary, true));
                todayCard.addView(MonokaiWidgets.createSpacer(this, 10f));
                todayCard.addView(MonokaiWidgets.createButton(
                        this, "Já tomei hoje", theme.green, theme.textOnAccent, v -> {
                            AlarmScheduler.markTakenToday(this);
                            MonokaiWidgets.showToast(this, theme, "Dose de hoje registrada!", theme.green);
                            onResume();
                        }));
            }

            root.addView(todayCard);
            root.addView(MonokaiWidgets.createSpacer(this, 16f));

            // Título do Histórico
            root.addView(MonokaiWidgets.createText(this, "Histórico de Doses", 17f, theme.textPrimary, true));
            root.addView(MonokaiWidgets.createSpacer(this, 10f));

            listContainer = new LinearLayout(this);
            listContainer.setOrientation(LinearLayout.VERTICAL);
            renderHistoryList();
            root.addView(listContainer);

            scroll.addView(root);
            setContentView(scroll);
            MonokaiTheme.setupWindow(this, scroll, cfg.darkTheme);
        }

        private void renderHistoryList() {
            listContainer.removeAllViews();
            if (cfg.history == null || cfg.history.isEmpty()) {
                LinearLayout emptyCard = MonokaiWidgets.createCard(this, theme);
                emptyCard.addView(MonokaiWidgets.createText(
                        this,
                        "Nenhum registro ainda. Quando você tomar o anticoncepcional, os horários e eventuais atrasos aparecerão aqui.",
                        13f, theme.textSecondary, false));
                listContainer.addView(emptyCard);
                return;
            }

            String todayStr = LocalDate.now().format(CycleHelper.DATE_FMT);
            String yesterdayStr = LocalDate.now().minusDays(1).format(CycleHelper.DATE_FMT);

            for (PillLogEntry e : cfg.history) {
                LinearLayout item = MonokaiWidgets.createCard(this, theme);
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                ilp.bottomMargin = MonokaiTheme.dp(this, 10f);

                LinearLayout topRow = new LinearLayout(this);
                topRow.setOrientation(LinearLayout.HORIZONTAL);
                topRow.setGravity(Gravity.CENTER_VERTICAL);

                String dateLabel = CycleHelper.formatBrDate(e.date);
                if (todayStr.equals(e.date)) dateLabel += " • Hoje";
                else if (yesterdayStr.equals(e.date)) dateLabel += " • Ontem";

                TextView dateTv = MonokaiWidgets.createText(this, dateLabel, 14f, theme.textPrimary, true);
                dateTv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                topRow.addView(dateTv);

                TextView badge;
                if (PillLogEntry.STATUS_PAUSE.equals(e.status)) {
                    badge = MonokaiWidgets.createBadge(this, "Pausa", theme.textSecondary);
                } else if (PillLogEntry.STATUS_FORGOTTEN.equals(e.status)) {
                    badge = MonokaiWidgets.createBadge(this, "Esquecido", theme.pink);
                } else if (e.delayMinutes > 0) {
                    badge = MonokaiWidgets.createBadge(this, "Atrasado", theme.orange);
                } else {
                    badge = MonokaiWidgets.createBadge(this, "No horário", theme.green);
                }
                topRow.addView(badge);
                item.addView(topRow);

                item.addView(MonokaiWidgets.createSpacer(this, 6f));

                if (PillLogEntry.STATUS_TAKEN.equals(e.status)) {
                    String line = "Tomado às " + e.takenTime + " (habitual: " + e.expectedTime + ")";
                    item.addView(MonokaiWidgets.createText(this, line, 13f, theme.textSecondary, false));
                    if (e.delayMinutes > 0) {
                        item.addView(MonokaiWidgets.createSpacer(this, 4f));
                        item.addView(MonokaiWidgets.createText(
                                this, "Tempo de atraso: " + CycleHelper.formatDelay(e.delayMinutes),
                                13f, theme.orange, true));
                    }
                } else if (PillLogEntry.STATUS_FORGOTTEN.equals(e.status)) {
                    item.addView(MonokaiWidgets.createText(
                            this, "Dose não registrada neste dia (horário previsto: " + e.expectedTime + ")",
                            13f, theme.pink, false));
                } else {
                    item.addView(MonokaiWidgets.createText(
                            this, "Dia de pausa do Ciclo 21", 13f, theme.textSecondary, false));
                }

                listContainer.addView(item, ilp);
            }
        }
    }
    public static class SettingsActivity extends Activity {
        private static final int REQ_EXPORT_JSON = 3101;
        private static final int REQ_IMPORT_JSON = 3102;

        private CicloConfig cfg;
        private MonokaiTheme theme;

        @Override
        protected void onCreate(Bundle savedInstanceState) {
            super.onCreate(savedInstanceState);
        }

        @Override
        protected void onResume() {
            super.onResume();
            cfg = CicloStorage.load(this);
            theme = MonokaiTheme.of(cfg.darkTheme);
            buildUi();
        }

        private void buildUi() {
            ScrollView scroll = new ScrollView(this);
            scroll.setFillViewport(true);

            LinearLayout root = new LinearLayout(this);
            root.setOrientation(LinearLayout.VERTICAL);
            int p = MonokaiTheme.dp(this, 18f);
            root.setPadding(p, p, p, p);

            // Top Bar
            LinearLayout topBar = new LinearLayout(this);
            topBar.setOrientation(LinearLayout.HORIZONTAL);
            topBar.setGravity(Gravity.CENTER_VERTICAL);

            MonokaiIconView backBtn = new MonokaiIconView(this, MonokaiIconView.Icon.BACK, theme.textPrimary);
            int btnBox = MonokaiTheme.dp(this, 40f);
            int btnPad = MonokaiTheme.dp(this, 8f);
            backBtn.setPadding(btnPad, btnPad, btnPad, btnPad);
            backBtn.setBackground(MonokaiTheme.rippleRoundRect(this, theme.surface, theme.border, 1f, 12f));
            backBtn.setClickable(true);
            backBtn.setOnClickListener(v -> finish());
            topBar.addView(backBtn, new LinearLayout.LayoutParams(btnBox, btnBox));

            TextView title = MonokaiWidgets.createText(this, "Configurações", 20f, theme.textPrimary, true);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            tlp.leftMargin = MonokaiTheme.dp(this, 12f);
            topBar.addView(title, tlp);

            root.addView(topBar);
            root.addView(MonokaiWidgets.createSpacer(this, 16f));

            // 1. Ciclo e Horários (todas as informações do setup)
            LinearLayout cycleCard = MonokaiWidgets.createCard(this, theme);
            cycleCard.addView(MonokaiWidgets.createText(this, "Ciclo 21 e Lembretes", 16f, theme.textPrimary, true));
            cycleCard.addView(MonokaiWidgets.createSpacer(this, 12f));

            cycleCard.addView(MonokaiWidgets.createText(this, "Modo de uso", 13f, theme.textSecondary, true));
            cycleCard.addView(MonokaiWidgets.createSpacer(this, 6f));
            String currentModeLabel = cfg.continuousMode
                    ? "Uso contínuo (sem pausas)"
                    : "Uso com pausas (21 dias + 7 dias de pausa)";
            cycleCard.addView(MonokaiWidgets.createDropdown(
                    this,
                    theme,
                    currentModeLabel,
                    Arrays.asList("Uso com pausas (21 dias + 7 dias de pausa)", "Uso contínuo (sem pausas)"),
                    idx -> {
                        cfg.continuousMode = (idx == 1);
                        if (!cfg.continuousMode && (cfg.pauseWeekStartDate == null || cfg.pauseWeekStartDate.isEmpty())) {
                            LocalDate start = CycleHelper.parseDate(cfg.startDate);
                            if (start == null) start = LocalDate.now();
                            cfg.pauseWeekStartDate = start.plusDays(21).format(CycleHelper.DATE_FMT);
                        }
                        saveAndReschedule("Modo de uso atualizado");
                        buildUi();
                    }
            ));
            cycleCard.addView(MonokaiWidgets.createSpacer(this, 12f));

            if (!cfg.continuousMode) {
                String pauseLabel = "Definir semana de pausa";
                LocalDate ps = CycleHelper.parseDate(cfg.pauseWeekStartDate);
                if (ps != null) {
                    pauseLabel = "Semana de pausa: " + ps.format(CycleHelper.BR_DATE_FMT)
                            + " a " + ps.plusDays(6).format(CycleHelper.BR_DATE_FMT);
                }
                cycleCard.addView(MonokaiWidgets.createOutlineButton(
                        this, theme, pauseLabel, theme.textPrimary, v -> openPauseWeekModal()));
                cycleCard.addView(MonokaiWidgets.createSpacer(this, 10f));
            }

            String startStr = cfg.startDate.isEmpty() ? "Não definido" : CycleHelper.formatBrDate(cfg.startDate);
            cycleCard.addView(MonokaiWidgets.createOutlineButton(
                    this, theme, "Dia de início do ciclo: " + startStr, theme.textPrimary, v -> openStartDateModal()));
            cycleCard.addView(MonokaiWidgets.createSpacer(this, 10f));

            cycleCard.addView(MonokaiWidgets.createOutlineButton(
                    this, theme, "Editar dias esquecidos", theme.textPrimary, v -> openForgottenDaysModal()));
            cycleCard.addView(MonokaiWidgets.createSpacer(this, 10f));

            cycleCard.addView(MonokaiWidgets.createOutlineButton(
                    this, theme, "Horário habitual do alarme: " + cfg.usualTime, theme.textPrimary,
                    v -> MonokaiWidgets.showTimePickerModal(this, theme, "Horário habitual", cfg.usualTime, hhmm -> {
                        cfg.usualTime = hhmm;
                        saveAndReschedule("Horário atualizado para " + hhmm);
                        buildUi();
                    })));
            cycleCard.addView(MonokaiWidgets.createSpacer(this, 10f));

            // Status de hoje
            String todayStr = LocalDate.now().format(CycleHelper.DATE_FMT);
            PillLogEntry todayEntry = cfg.findEntryForDate(todayStr);
            String todayBtnLabel = (todayEntry != null && PillLogEntry.STATUS_TAKEN.equals(todayEntry.status))
                    ? "Hoje: Já tomado às " + todayEntry.takenTime + " (alterar)"
                    : "Hoje: Definir horário planejado / marcar tomado";
            cycleCard.addView(MonokaiWidgets.createOutlineButton(
                    this, theme, todayBtnLabel, theme.textPrimary, v -> openTodayStatusModal()));

            root.addView(cycleCard);
            root.addView(MonokaiWidgets.createSpacer(this, 14f));

            // 2. Aparência (Monokai Pro Claro / Escuro)
            LinearLayout themeCard = MonokaiWidgets.createCard(this, theme);
            LinearLayout themeRow = new LinearLayout(this);
            themeRow.setOrientation(LinearLayout.HORIZONTAL);
            themeRow.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout themeTextCol = new LinearLayout(this);
            themeTextCol.setOrientation(LinearLayout.VERTICAL);
            themeTextCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            themeTextCol.addView(MonokaiWidgets.createText(this, "Tema Monokai Pro Escuro", 15f, theme.textPrimary, true));
            themeTextCol.addView(MonokaiWidgets.createText(this, "Alterne entre Monokai Pro Escuro e Claro", 12f, theme.textSecondary, false));
            themeRow.addView(themeTextCol);

            MonokaiWidgets.MonokaiSwitch themeSwitch = new MonokaiWidgets.MonokaiSwitch(this, theme, cfg.darkTheme);
            themeSwitch.setOnCheckedChangeListener(checked -> {
                cfg.darkTheme = checked;
                CicloStorage.save(this, cfg);
                theme = MonokaiTheme.of(cfg.darkTheme);
                buildUi();
            });
            themeRow.addView(themeSwitch);
            themeCard.addView(themeRow);
            root.addView(themeCard);
            root.addView(MonokaiWidgets.createSpacer(this, 14f));

            // 3. Permissões & Bateria + Teste de Alarme
            LinearLayout permCard = MonokaiWidgets.createCard(this, theme);
            permCard.addView(MonokaiWidgets.createText(this, "Bateria, Permissões e Alarme", 16f, theme.textPrimary, true));
            permCard.addView(MonokaiWidgets.createSpacer(this, 10f));

            addPermStatusRow(permCard, "Otimização de bateria desativada",
                    PermissionHelper.isIgnoringBatteryOptimizations(this),
                    () -> PermissionHelper.requestIgnoreBatteryOptimizations(this));
            addPermStatusRow(permCard, "Permissão de notificações",
                    PermissionHelper.hasNotificationPermission(this),
                    () -> PermissionHelper.openNotificationSettings(this));
            addPermStatusRow(permCard, "Alarmes exatos",
                    PermissionHelper.canScheduleExactAlarms(this),
                    () -> PermissionHelper.requestExactAlarmPermission(this));
            addPermStatusRow(permCard, "Tela cheia na tela de bloqueio",
                    PermissionHelper.canUseFullScreenIntent(this),
                    () -> PermissionHelper.requestFullScreenIntentPermission(this));

            permCard.addView(MonokaiWidgets.createSpacer(this, 8f));
            permCard.addView(MonokaiWidgets.createButton(
                    this, "Testar alarme agora", theme.pink, theme.textOnAccent,
                    v -> AlarmScheduler.triggerTestAlarm(this)));

            root.addView(permCard);
            root.addView(MonokaiWidgets.createSpacer(this, 14f));

            // 4. Portabilidade JSON (v3) e Backup
            LinearLayout backupCard = MonokaiWidgets.createCard(this, theme);
            backupCard.addView(MonokaiWidgets.createText(this, "Backup e Portabilidade JSON (v3)", 16f, theme.textPrimary, true));
            backupCard.addView(MonokaiWidgets.createSpacer(this, 6f));
            backupCard.addView(MonokaiWidgets.createText(
                    this,
                    "Backup na nuvem nativo do Android ativo automaticamente ao salvar. Você também pode exportar ou importar seus dados em JSON.",
                    12f, theme.textSecondary, false));
            backupCard.addView(MonokaiWidgets.createSpacer(this, 12f));

            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            blp.bottomMargin = MonokaiTheme.dp(this, 8f);

            backupCard.addView(MonokaiWidgets.createOutlineButton(
                    this, theme, "Exportar arquivo .json", theme.textPrimary, v -> startExportJson()), blp);
            backupCard.addView(MonokaiWidgets.createOutlineButton(
                    this, theme, "Copiar JSON para área de transferência", theme.textPrimary, v -> copyJsonToClipboard()), blp);
            backupCard.addView(MonokaiWidgets.createOutlineButton(
                    this, theme, "Importar arquivo .json", theme.textPrimary, v -> startImportJson()), blp);

            root.addView(backupCard);
            root.addView(MonokaiWidgets.createSpacer(this, 24f));

            scroll.addView(root);
            setContentView(scroll);
            MonokaiTheme.setupWindow(this, scroll, cfg.darkTheme);
        }

        private void addPermStatusRow(LinearLayout parent, String label, boolean ok, Runnable fixAction) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.bottomMargin = MonokaiTheme.dp(this, 8f);
            TextView tv = MonokaiWidgets.createText(this, label, 13f, theme.textPrimary, false);
            tv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(tv);
            if (ok) {
                row.addView(MonokaiWidgets.createBadge(this, "OK", theme.green));
            } else {
                row.addView(MonokaiWidgets.createOutlineButton(this, theme, "Corrigir", theme.orange, v -> fixAction.run()));
            }
            parent.addView(row, rlp);
        }

        private void openPauseWeekModal() {
            MonokaiCalendarView cal = new MonokaiCalendarView(this, theme, MonokaiCalendarView.Mode.PAUSE_WEEK);
            LocalDate cur = CycleHelper.parseDate(cfg.pauseWeekStartDate);
            if (cur != null) cal.setPauseWeekStart(cur);
            showCalendarModal("Selecionar semana de pausa", cal, () -> {
                if (cal.getPauseWeekStart() != null) {
                    cfg.pauseWeekStartDate = cal.getPauseWeekStart().format(CycleHelper.DATE_FMT);
                    saveAndReschedule("Semana de pausa atualizada");
                    buildUi();
                }
            });
        }

        private void openStartDateModal() {
            MonokaiCalendarView cal = new MonokaiCalendarView(this, theme, MonokaiCalendarView.Mode.SINGLE_DATE);
            LocalDate cur = CycleHelper.parseDate(cfg.startDate);
            if (cur != null) cal.setSelectedDate(cur);
            showCalendarModal("Dia de início do ciclo", cal, () -> {
                cfg.startDate = cal.getSelectedDate().format(CycleHelper.DATE_FMT);
                saveAndReschedule("Data de início atualizada");
                buildUi();
            });
        }

        private void openForgottenDaysModal() {
            LocalDate start = CycleHelper.parseDate(cfg.startDate);
            if (start == null || !start.isBefore(LocalDate.now())) {
                MonokaiWidgets.showToast(this, theme, "Nenhum dia anterior ao dia de hoje.", theme.yellow);
                return;
            }
            Set<String> currentForgotten = new HashSet<>();
            for (PillLogEntry e : cfg.history) {
                if (PillLogEntry.STATUS_FORGOTTEN.equals(e.status)) {
                    currentForgotten.add(e.date);
                }
            }
            MonokaiCalendarView cal = new MonokaiCalendarView(this, theme, MonokaiCalendarView.Mode.FORGOTTEN_DAYS);
            cal.setForgottenRange(start, currentForgotten);
            showCalendarModal("Marcar dias esquecidos", cal, () -> {
                CycleHelper.populatePastHistoryFromSetup(cfg, start, cal.getForgottenDates());
                saveAndReschedule("Dias esquecidos atualizados");
                buildUi();
            });
        }

        private void openTodayStatusModal() {
            String todayStr = LocalDate.now().format(CycleHelper.DATE_FMT);
            MonokaiWidgets.showModalList(
                    this,
                    theme,
                    "Status de hoje",
                    Arrays.asList(
                            "Marcar como já tomado agora",
                            "Definir horário planejado para hoje (pendente)"
                    ),
                    idx -> {
                        if (idx == 0) {
                            AlarmScheduler.markTakenToday(this);
                            cfg = CicloStorage.load(this);
                            MonokaiWidgets.showToast(this, theme, "Hoje marcado como tomado!", theme.green);
                            buildUi();
                        } else {
                            cfg.removeEntryForDate(todayStr);
                            String initial = !cfg.todayOverrideTime.isEmpty() ? cfg.todayOverrideTime : cfg.usualTime;
                            MonokaiWidgets.showTimePickerModal(this, theme, "Horário planejado hoje", initial, hhmm -> {
                                cfg.todayOverrideDate = todayStr;
                                cfg.todayOverrideTime = hhmm;
                                saveAndReschedule("Alarme de hoje definido para " + hhmm);
                                buildUi();
                            });
                        }
                    }
            );
        }

        private void showCalendarModal(String title, MonokaiCalendarView cal, Runnable onConfirm) {
            ViewGroup contentRoot = findViewById(android.R.id.content);
            if (contentRoot == null) return;

            FrameLayout backdrop = new FrameLayout(this);
            backdrop.setBackgroundColor(MonokaiTheme.withAlpha(0xFF000000, 175));
            backdrop.setClickable(true);

            LinearLayout card = MonokaiWidgets.createCard(this, theme);
            FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
            int m = MonokaiTheme.dp(this, 18f);
            clp.setMargins(m, m, m, m);

            card.addView(MonokaiWidgets.createText(this, title, 16f, theme.textPrimary, true));
            card.addView(MonokaiWidgets.createSpacer(this, 12f));
            card.addView(cal);
            card.addView(MonokaiWidgets.createSpacer(this, 14f));

            LinearLayout actions = new LinearLayout(this);
            actions.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            alp.setMargins(MonokaiTheme.dp(this, 4f), 0, MonokaiTheme.dp(this, 4f), 0);
            actions.addView(MonokaiWidgets.createOutlineButton(
                    this, theme, "Cancelar", theme.textSecondary, v -> contentRoot.removeView(backdrop)), alp);
            actions.addView(MonokaiWidgets.createButton(
                    this, "Salvar", theme.green, theme.textOnAccent, v -> {
                        contentRoot.removeView(backdrop);
                        onConfirm.run();
                    }), alp);
            card.addView(actions);

            backdrop.addView(card, clp);
            contentRoot.addView(backdrop, new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }

        private void saveAndReschedule(String toastMsg) {
            CicloStorage.save(this, cfg);
            AlarmScheduler.scheduleNextAlarm(this);
            MonokaiWidgets.showToast(this, theme, toastMsg, theme.green);
        }

        private void startExportJson() {
            Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("application/json");
            intent.putExtra(Intent.EXTRA_TITLE, "ciclo21_backup_v3.json");
            startActivityForResult(intent, REQ_EXPORT_JSON);
        }

        private void startImportJson() {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("*/*");
            startActivityForResult(intent, REQ_IMPORT_JSON);
        }

        private void copyJsonToClipboard() {
            String json = CicloStorage.toJson(cfg);
            ClipboardManager cm = getSystemService(ClipboardManager.class);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("Ciclo21 JSON", json));
                MonokaiWidgets.showToast(this, theme, "JSON copiado para a área de transferência!", theme.cyan);
            }
        }

        @Override
        protected void onActivityResult(int requestCode, int resultCode, Intent data) {
            super.onActivityResult(requestCode, resultCode, data);
            if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
            Uri uri = data.getData();

            if (requestCode == REQ_EXPORT_JSON) {
                try (OutputStream os = getContentResolver().openOutputStream(uri)) {
                    if (os != null) {
                        os.write(CicloStorage.toJson(cfg).getBytes(StandardCharsets.UTF_8));
                        MonokaiWidgets.showToast(this, theme, "Backup JSON exportado!", theme.green);
                    }
                } catch (Exception e) {
                    MonokaiWidgets.showToast(this, theme, "Erro ao exportar JSON", theme.pink);
                }
            } else if (requestCode == REQ_IMPORT_JSON) {
                try (InputStream is = getContentResolver().openInputStream(uri)) {
                    if (is == null) return;
                    ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    byte[] buf = new byte[4096];
                    int n;
                    while ((n = is.read(buf)) != -1) {
                        bos.write(buf, 0, n);
                    }
                    final String raw = bos.toString(StandardCharsets.UTF_8.name());
                    MonokaiWidgets.showModalList(
                            this,
                            theme,
                            "Como deseja importar?",
                            Arrays.asList("Mesclar com dados atuais", "Substituir dados atuais"),
                            idx -> {
                                boolean ok = CicloStorage.importJson(this, raw, idx == 0);
                                if (ok) {
                                    cfg = CicloStorage.load(this);
                                    AlarmScheduler.scheduleNextAlarm(this);
                                    MonokaiWidgets.showToast(this, theme, "Dados importados com sucesso!", theme.green);
                                    buildUi();
                                } else {
                                    MonokaiWidgets.showToast(this, theme, "Arquivo JSON inválido", theme.pink);
                                }
                            }
                    );
                } catch (Exception e) {
                    MonokaiWidgets.showToast(this, theme, "Erro ao ler arquivo JSON", theme.pink);
                }
            }
        }
    }
}
