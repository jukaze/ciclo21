package br.com.ciclo21;

import android.Manifest;
import android.animation.ValueAnimator;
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
import android.graphics.CornerPathEffect;
import android.graphics.Insets;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.Icon;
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
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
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
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.time.temporal.ChronoUnit;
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
    public static final String CHANNEL_REMINDER_ID = "ciclo21_reminder_channel";
    private static final Locale PT_BR = Locale.forLanguageTag("pt-BR");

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
        alarmChannel.enableVibration(false);
        alarmChannel.setSound(null, null);
        nm.createNotificationChannel(alarmChannel);

        NotificationChannel reminderChannel = new NotificationChannel(
                CHANNEL_REMINDER_ID,
                "Lembrete Prévio (3h antes)",
                NotificationManager.IMPORTANCE_HIGH
        );
        reminderChannel.setDescription("Notificação diária enviada cerca de 3 horas antes do horário da pílula");
        reminderChannel.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        reminderChannel.enableVibration(true);
        nm.createNotificationChannel(reminderChannel);
    }

    public static class PillLogEntry {
        public static final String STATUS_TAKEN = "TAKEN";
        public static final String STATUS_FORGOTTEN = "FORGOTTEN";
        public static final String STATUS_PAUSE = "PAUSE";

        public String date;
        public String status;
        public String expectedTime;
        public String takenTime;
        public int delayMinutes;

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

    public static class MonthlyStats {
        public int onTime = 0;
        public int delayed = 0;
        public int forgotten = 0;
        public int pause = 0;

        public int totalActive() {
            return onTime + delayed + forgotten;
        }

        public int totalTaken() {
            return onTime + delayed;
        }

        public int adherencePercent() {
            int total = totalActive();
            if (total <= 0) return -1;
            return Math.round((totalTaken() * 100f) / total);
        }
    }

    public static class CicloConfig {
        public boolean setupCompleted = false;
        public boolean continuousMode = false;
        public String startDate = "";
        public String pauseWeekStartDate = "";
        public String usualTime = "21:00";
        public String todayOverrideTime = "";
        public String todayOverrideDate = "";
        public int snoozeCount = 0;
        public long snoozeUntilMillis = 0L;
        public boolean darkTheme = true;
        public boolean alertsEnabled = true;
        public boolean preReminderEnabled = true;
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
        public static final int PRE_REMINDER_HOURS = 3;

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
            return String.format(Locale.US, "%02d:%02d", hour, minute);
        }

        public static String formatBrDate(String isoDate) {
            LocalDate d = parseDate(isoDate);
            return d != null ? d.format(BR_DATE_FMT) : isoDate;
        }

        public static String formatMonthYear(YearMonth ym) {
            String mName = ym.getMonth().getDisplayName(TextStyle.FULL, PT_BR);
            if (!mName.isEmpty()) {
                mName = mName.substring(0, 1).toUpperCase(PT_BR) + mName.substring(1);
            }
            return mName + " " + ym.getYear();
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

        public static int computeEarlyMinutes(String expectedHHmm, String takenHHmm) {
            LocalTime exp = parseTime(expectedHHmm);
            LocalTime tak = parseTime(takenHHmm);
            long diff = ChronoUnit.MINUTES.between(tak, exp);
            return diff > 0 ? (int) diff : 0;
        }

        public static String formatEarly(int earlyMinutes) {
            if (earlyMinutes <= 0) return "";
            int h = earlyMinutes / 60;
            int m = earlyMinutes % 60;
            if (h > 0 && m > 0) return h + "h " + m + "min antes";
            if (h > 0) return h + "h antes";
            return m + " min antes";
        }

        public static String getPreReminderTimeLabel(String usualHHmm) {
            LocalTime t = parseTime(usualHHmm);
            return t.minusHours(PRE_REMINDER_HOURS).format(TIME_FMT);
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
                int pauseDay;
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
                int mod = Math.floorMod(diff, 28);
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
            if (cfg == null || !cfg.setupCompleted || !cfg.alertsEnabled) return null;
            ZoneId zone = ZoneId.systemDefault();
            long nowMillis = now.atZone(zone).toInstant().toEpochMilli();
            if (cfg.snoozeUntilMillis > nowMillis) {
                LocalDateTime snoozeDt = LocalDateTime.ofInstant(Instant.ofEpochMilli(cfg.snoozeUntilMillis), zone);
                if (!isPauseDay(cfg, snoozeDt.toLocalDate())) {
                    return snoozeDt;
                }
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

        public static LocalDateTime getNextReminderDateTime(CicloConfig cfg, LocalDateTime now) {
            if (cfg == null || !cfg.setupCompleted || !cfg.alertsEnabled || !cfg.preReminderEnabled) return null;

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
                LocalDateTime reminderCandidate = LocalDateTime.of(d, t).minusHours(PRE_REMINDER_HOURS);
                if (isPauseDay(cfg, reminderCandidate.toLocalDate())) {
                    LocalDateTime midnight = d.atStartOfDay();
                    if (midnight.isAfter(now)) {
                        return midnight;
                    }
                    continue;
                }
                if (reminderCandidate.isAfter(now)) {
                    return reminderCandidate;
                }
            }
            return null;
        }

        public static LocalDate getNextPendingDoseDateForReminder(CicloConfig cfg, LocalDateTime now) {
            if (cfg == null || !cfg.setupCompleted) return null;
            if (isPauseDay(cfg, now.toLocalDate())) return null;
            LocalDate today = now.toLocalDate();
            LocalDate start = parseDate(cfg.startDate);
            if (start == null) start = today;

            for (int offset = 0; offset <= 1; offset++) {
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
                LocalDateTime doseTime = LocalDateTime.of(d, t);
                long minsUntil = ChronoUnit.MINUTES.between(now, doseTime);
                if (minsUntil >= 0 && minsUntil <= (PRE_REMINDER_HOURS * 60 + 45)) {
                    return d;
                }
            }
            return null;
        }

        public static boolean isEntryPauseDay(CicloConfig cfg, PillLogEntry e) {
            if (e == null) return false;
            if (PillLogEntry.STATUS_PAUSE.equals(e.status)) return true;
            LocalDate d = parseDate(e.date);
            return d != null && isPauseDay(cfg, d);
        }

        public static MonthlyStats computeMonthlyStats(CicloConfig cfg, YearMonth month) {
            MonthlyStats stats = new MonthlyStats();
            if (cfg == null || cfg.history == null || month == null) return stats;
            for (PillLogEntry e : cfg.history) {
                LocalDate d = parseDate(e.date);
                if (d == null || !YearMonth.from(d).equals(month)) continue;
                if (isPauseDay(cfg, d) || PillLogEntry.STATUS_PAUSE.equals(e.status)) {
                    stats.pause++;
                } else if (PillLogEntry.STATUS_FORGOTTEN.equals(e.status)) {
                    stats.forgotten++;
                } else if (PillLogEntry.STATUS_TAKEN.equals(e.status)) {
                    if (e.delayMinutes > 0) {
                        stats.delayed++;
                    } else {
                        stats.onTime++;
                    }
                }
            }
            return stats;
        }

        public static List<PillLogEntry> getEntriesForMonth(CicloConfig cfg, YearMonth month) {
            List<PillLogEntry> list = new ArrayList<>();
            if (cfg == null || cfg.history == null || month == null) return list;
            for (PillLogEntry e : cfg.history) {
                LocalDate d = parseDate(e.date);
                if (d != null && YearMonth.from(d).equals(month)) {
                    list.add(e);
                }
            }
            return list;
        }

        public static LocalDate estimateStartDateFromPauseWeek(LocalDate pauseStart, LocalDate today) {
            if (pauseStart == null) return today.minusDays(7);
            LocalDate candidate = pauseStart.minusDays(21);
            while (candidate.isAfter(today)) {
                candidate = candidate.minusDays(28);
            }
            while (!candidate.plusDays(28).isAfter(today)) {
                candidate = candidate.plusDays(28);
            }
            return candidate;
        }

        public static void syncPauseDaysInHistory(CicloConfig cfg) {
            if (cfg == null || cfg.history == null) return;
            for (int i = cfg.history.size() - 1; i >= 0; i--) {
                PillLogEntry e = cfg.history.get(i);
                LocalDate d = parseDate(e.date);
                if (d == null) continue;
                if (isPauseDay(cfg, d)) {
                    e.status = PillLogEntry.STATUS_PAUSE;
                    e.expectedTime = "";
                    e.takenTime = "";
                    e.delayMinutes = 0;
                } else if (PillLogEntry.STATUS_PAUSE.equals(e.status)) {
                    cfg.history.remove(i);
                }
            }
        }

        public static void populatePastHistoryFromSetup(CicloConfig cfg, LocalDate start, Set<String> forgottenDates) {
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
            syncPauseDaysInHistory(cfg);
        }
    }

    public static final class CicloStorage {
        public static final String PREFS_NAME = "ciclo21_prefs";
        public static final String DATA_FILE_NAME = "ciclo21_data.json";
        public static final int JSON_SCHEMA_VERSION = 3;

        private static final String KEY_DARK_THEME = "dark_theme";
        private static final String KEY_SETUP_COMPLETED = "setup_completed";
        private static final String KEY_ALERTS_ENABLED = "alerts_enabled";
        private static final String KEY_PRE_REMINDER_ENABLED = "pre_reminder_enabled";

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
            cfg.alertsEnabled = prefs.getBoolean(KEY_ALERTS_ENABLED, true);
            cfg.preReminderEnabled = prefs.getBoolean(KEY_PRE_REMINDER_ENABLED, true);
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
                    .putBoolean(KEY_ALERTS_ENABLED, cfg.alertsEnabled)
                    .putBoolean(KEY_PRE_REMINDER_ENABLED, cfg.preReminderEnabled)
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
                configObj.put("alertsEnabled", cfg.alertsEnabled);
                configObj.put("preReminderEnabled", cfg.preReminderEnabled);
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
                cfg.alertsEnabled = c.optBoolean("alertsEnabled", true);
                cfg.preReminderEnabled = c.optBoolean("preReminderEnabled", true);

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
                CycleHelper.syncPauseDaysInHistory(cfg);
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
                current.alertsEnabled = incoming.alertsEnabled;
                current.preReminderEnabled = incoming.preReminderEnabled;
            }
            for (PillLogEntry e : incoming.history) {
                current.upsertEntry(e);
            }
            CycleHelper.syncPauseDaysInHistory(current);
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
                activity.requestPermissions(
                        new String[]{Manifest.permission.POST_NOTIFICATIONS},
                        REQ_POST_NOTIFICATIONS
                );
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
        private static final int REMINDER_REQUEST_CODE = 2104;
        private static final int REMINDER_NOTIFICATION_ID = 2122;
        private static final int REMINDER_TEST_NOTIFICATION_ID = 2123;
        private static final int REMINDER_TEST_REQUEST_CODE = 2108;
        public static final long SNOOZE_INTERVAL_MS = 10L * 60L * 1000L;

        private AlarmScheduler() {}

        public static void scheduleNextAlarm(Context context) {
            CicloConfig cfg = CicloStorage.load(context);
            cancelAlarm(context);
            cancelReminder(context);
            if (!cfg.setupCompleted || !cfg.alertsEnabled) return;

            LocalDateTime next = CycleHelper.getNextAlarmDateTime(cfg, LocalDateTime.now());
            if (next != null) {
                long triggerAtMillis = next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
                scheduleExactAt(context, triggerAtMillis);
            }

            if (cfg.preReminderEnabled) {
                scheduleNextReminder(context, cfg);
            }
        }

        public static void scheduleNextReminder(Context context) {
            CicloConfig cfg = CicloStorage.load(context);
            cancelReminderOnly(context);
            scheduleNextReminder(context, cfg);
        }

        private static void scheduleNextReminder(Context context, CicloConfig cfg) {
            if (!cfg.setupCompleted || !cfg.alertsEnabled || !cfg.preReminderEnabled) return;
            LocalDateTime nextReminder = CycleHelper.getNextReminderDateTime(cfg, LocalDateTime.now());
            if (nextReminder == null) return;

            AlarmManager am = context.getSystemService(AlarmManager.class);
            if (am == null) return;

            long triggerAtMillis = nextReminder.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
            Intent intent = new Intent(context, ReminderReceiver.class);
            intent.setAction(ReminderReceiver.ACTION_SHOW_REMINDER);
            PendingIntent pi = PendingIntent.getBroadcast(
                    context,
                    REMINDER_REQUEST_CODE,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
            );
            try {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi);
            } catch (SecurityException e) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi);
            }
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

        private static void cancelReminderOnly(Context context) {
            AlarmManager am = context.getSystemService(AlarmManager.class);
            if (am == null) return;
            Intent intent = new Intent(context, ReminderReceiver.class);
            intent.setAction(ReminderReceiver.ACTION_SHOW_REMINDER);
            PendingIntent pi = PendingIntent.getBroadcast(
                    context,
                    REMINDER_REQUEST_CODE,
                    intent,
                    PendingIntent.FLAG_NO_CREATE | PendingIntent.FLAG_IMMUTABLE
            );
            if (pi != null) {
                am.cancel(pi);
                pi.cancel();
            }
        }

        public static void cancelReminder(Context context) {
            cancelReminderOnly(context);
            dismissReminderNotification(context);
        }

        public static void dismissReminderNotification(Context context) {
            NotificationManager nm = context.getSystemService(NotificationManager.class);
            if (nm != null) {
                nm.cancel(REMINDER_NOTIFICATION_ID);
            }
        }

        public static void dismissTestReminderNotification(Context context) {
            NotificationManager nm = context.getSystemService(NotificationManager.class);
            if (nm != null) {
                nm.cancel(REMINDER_TEST_NOTIFICATION_ID);
            }
        }

        public static void showPreReminderNotification(Context context, String expectedTimeHHmm) {
            showPreReminderNotification(context, expectedTimeHHmm, false);
        }

        public static void showPreReminderNotification(Context context, String expectedTimeHHmm, boolean isTest) {
            if (!PermissionHelper.hasNotificationPermission(context)) return;
            NotificationManager nm = context.getSystemService(NotificationManager.class);
            if (nm == null) return;

            Intent openIntent = new Intent(context, MainActivity.class);
            openIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent openPi = PendingIntent.getActivity(
                    context,
                    isTest ? 2109 : 2106,
                    openIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
            );

            Intent actionIntent = new Intent(context, ReminderReceiver.class);
            actionIntent.setAction(isTest ? ReminderReceiver.ACTION_DISMISS_TEST_REMINDER : ReminderReceiver.ACTION_MARK_TAKEN);
            PendingIntent actionPi = PendingIntent.getBroadcast(
                    context,
                    isTest ? REMINDER_TEST_REQUEST_CODE : 2105,
                    actionIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
            );

            Notification.Action action = new Notification.Action.Builder(
                    Icon.createWithResource(context, R.drawable.ic_notification),
                    isTest ? "Fechar teste" : "Já tomei",
                    actionPi
            ).build();

            String title = isTest ? "Lembrete Ciclo 21 (Teste)" : "Lembrete Ciclo 21";
            String text = isTest
                    ? "Teste de aviso (3h antes) para " + expectedTimeHHmm + ". Não altera seu histórico."
                    : "Faltam cerca de 3 horas para o seu anticoncepcional (" + expectedTimeHHmm + ").";

            Notification notification = new Notification.Builder(context, Ciclo21.CHANNEL_REMINDER_ID)
                    .setSmallIcon(R.drawable.ic_notification)
                    .setContentTitle(title)
                    .setContentText(text)
                    .setCategory(Notification.CATEGORY_REMINDER)
                    .setVisibility(Notification.VISIBILITY_PUBLIC)
                    .setAutoCancel(true)
                    .setContentIntent(openPi)
                    .addAction(action)
                    .build();

            nm.notify(isTest ? REMINDER_TEST_NOTIFICATION_ID : REMINDER_NOTIFICATION_ID, notification);
        }

        public static void snooze10Minutes(Context context) {
            CicloConfig cfg = CicloStorage.load(context);
            stopAlarmService(context);
            if (!cfg.alertsEnabled || CycleHelper.isPauseDay(cfg, LocalDate.now())) {
                cfg.snoozeCount = 0;
                cfg.snoozeUntilMillis = 0L;
                CicloStorage.save(context, cfg);
                scheduleNextAlarm(context);
                return;
            }
            long targetMillis = System.currentTimeMillis() + SNOOZE_INTERVAL_MS;
            LocalDate targetDate = Instant.ofEpochMilli(targetMillis)
                    .atZone(ZoneId.systemDefault()).toLocalDate();
            if (CycleHelper.isPauseDay(cfg, targetDate)) {
                cfg.snoozeCount = 0;
                cfg.snoozeUntilMillis = 0L;
                CicloStorage.save(context, cfg);
                scheduleNextAlarm(context);
                return;
            }
            cfg.snoozeCount = cfg.snoozeCount + 1;
            cfg.snoozeUntilMillis = targetMillis;
            CicloStorage.save(context, cfg);
            scheduleExactAt(context, targetMillis);
        }

        public static void markTakenToday(Context context) {
            CicloConfig cfg = CicloStorage.load(context);
            LocalDate today = LocalDate.now();
            String todayStr = today.format(CycleHelper.DATE_FMT);
            if (CycleHelper.isPauseDay(cfg, today)) {
                cfg.upsertEntry(new PillLogEntry(todayStr, PillLogEntry.STATUS_PAUSE, "", "", 0));
                cfg.snoozeCount = 0;
                cfg.snoozeUntilMillis = 0L;
                cfg.todayOverrideDate = "";
                cfg.todayOverrideTime = "";
                CicloStorage.save(context, cfg);
                stopAlarmService(context);
                dismissReminderNotification(context);
                scheduleNextAlarm(context);
                return;
            }

            LocalTime nowTime = LocalTime.now();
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
            dismissReminderNotification(context);
            scheduleNextAlarm(context);
        }

        public static void stopAlarmService(Context context) {
            try {
                Intent stopIntent = new Intent(context, AlarmForegroundService.class);
                stopIntent.setAction(AlarmForegroundService.ACTION_STOP_ALARM);
                context.startService(stopIntent);
            } catch (Exception ignored) {
            }
        }

        public static void triggerTestAlarm(Context context) {
            Intent startIntent = new Intent(context, AlarmForegroundService.class);
            startIntent.setAction(AlarmForegroundService.ACTION_START_ALARM);
            startIntent.putExtra(AlarmForegroundService.EXTRA_IS_TEST, true);
            context.startForegroundService(startIntent);
        }
    }

    public static class ReminderReceiver extends BroadcastReceiver {
        public static final String ACTION_SHOW_REMINDER = "br.com.ciclo21.action.SHOW_REMINDER";
        public static final String ACTION_MARK_TAKEN = "br.com.ciclo21.action.MARK_TAKEN_FROM_REMINDER";
        public static final String ACTION_DISMISS_TEST_REMINDER = "br.com.ciclo21.action.DISMISS_TEST_REMINDER";

        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent != null ? intent.getAction() : ACTION_SHOW_REMINDER;
            if (ACTION_DISMISS_TEST_REMINDER.equals(action)) {
                AlarmScheduler.dismissTestReminderNotification(context);
                return;
            }
            if (ACTION_MARK_TAKEN.equals(action)) {
                AlarmScheduler.markTakenToday(context);
                return;
            }

            CicloConfig cfg = CicloStorage.load(context);
            if (!cfg.setupCompleted || !cfg.alertsEnabled || !cfg.preReminderEnabled) {
                return;
            }

            if (CycleHelper.isPauseDay(cfg, LocalDate.now())) {
                AlarmScheduler.dismissReminderNotification(context);
                AlarmScheduler.scheduleNextReminder(context);
                return;
            }

            LocalDate targetDate = CycleHelper.getNextPendingDoseDateForReminder(cfg, LocalDateTime.now());
            if (targetDate != null && !CycleHelper.isPauseDay(cfg, targetDate)) {
                String expectedTime = CycleHelper.getScheduledAlarmTimeForDate(cfg, targetDate);
                AlarmScheduler.showPreReminderNotification(context, expectedTime);
            }
            AlarmScheduler.scheduleNextReminder(context);
        }
    }

    public static class AlarmReceiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context context, Intent intent) {
            CicloConfig cfg = CicloStorage.load(context);
            if (!cfg.setupCompleted || !cfg.alertsEnabled) {
                return;
            }
            if (CycleHelper.isPauseDay(cfg, LocalDate.now())) {
                cfg.snoozeCount = 0;
                cfg.snoozeUntilMillis = 0L;
                CicloStorage.save(context, cfg);
                AlarmScheduler.dismissReminderNotification(context);
                AlarmScheduler.scheduleNextAlarm(context);
                return;
            }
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
        public static final String EXTRA_IS_TEST = "br.com.ciclo21.extra.IS_TEST";
        private static final int NOTIFICATION_ID = 2121;

        private MediaPlayer mediaPlayer;
        private Vibrator vibrator;
        private PowerManager.WakeLock wakeLock;
        private boolean isRinging = false;
        private boolean currentIsTest = false;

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

            boolean isTest = intent != null && intent.getBooleanExtra(EXTRA_IS_TEST, false);
            if (isRinging && !currentIsTest && isTest) {
                return START_STICKY;
            }
            if (!isTest) {
                CicloConfig cfg = CicloStorage.load(this);
                if (!cfg.alertsEnabled || CycleHelper.isPauseDay(cfg, LocalDate.now())) {
                    stopForeground(STOP_FOREGROUND_REMOVE);
                    stopSelf();
                    AlarmScheduler.scheduleNextAlarm(this);
                    return START_NOT_STICKY;
                }
            }

            currentIsTest = isTest;
            startForegroundAlarm(isTest);
            return isTest ? START_NOT_STICKY : START_STICKY;
        }

        private void startForegroundAlarm(boolean isTest) {
            Intent fullScreenIntent = new Intent(this, AlarmActivity.class);
            fullScreenIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            fullScreenIntent.putExtra(EXTRA_IS_TEST, isTest);

            PendingIntent fullScreenPi = PendingIntent.getActivity(
                    this,
                    isTest ? 2107 : 2103,
                    fullScreenIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
            );

            String notifTitle = isTest ? "Hora do Ciclo 21 (Teste)" : "Hora do Ciclo 21";
            String notifText = isTest
                    ? "Teste de alarme — não altera seu registro nem o histórico"
                    : "Toque para confirmar se você já tomou o anticoncepcional";

            Notification notification = new Notification.Builder(this, Ciclo21.CHANNEL_ALARM_ID)
                    .setSmallIcon(R.drawable.ic_notification)
                    .setContentTitle(notifTitle)
                    .setContentText(notifText)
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

            try {
                startActivity(fullScreenIntent);
            } catch (Exception ignored) {
            }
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
            currentIsTest = false;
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
                this.bg = Color.parseColor("#19181A");
                this.surface = Color.parseColor("#221F22");
                this.surfaceElevated = Color.parseColor("#2D2A2E");
                this.border = Color.parseColor("#3D3A3E");
                this.textPrimary = Color.parseColor("#FCFCFA");
                this.textSecondary = Color.parseColor("#939293");
                this.pink = Color.parseColor("#FF6188");
                this.orange = Color.parseColor("#FC9867");
                this.yellow = Color.parseColor("#FFD866");
                this.green = Color.parseColor("#A9DC76");
                this.cyan = Color.parseColor("#78DCE8");
                this.purple = Color.parseColor("#AB9DF2");
                this.textOnAccent = Color.parseColor("#19181A");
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
            int rippleColor = Color.argb(46, 255, 255, 255);
            return new RippleDrawable(ColorStateList.valueOf(rippleColor), base, null);
        }

        public static Drawable rippleRoundRect(Context ctx, boolean dark, int fillColor, int strokeColor, float strokeDp, float radiusDp) {
            Drawable base = roundRect(ctx, fillColor, strokeColor, strokeDp, radiusDp);
            int rippleColor = dark ? Color.argb(46, 255, 255, 255) : Color.argb(28, 0, 0, 0);
            return new RippleDrawable(ColorStateList.valueOf(rippleColor), base, null);
        }

        public static int withAlpha(int color, int alpha) {
            return Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color));
        }

        public static void applyOpenTransition(Activity activity) {
            activity.overrideActivityTransition(
                    Activity.OVERRIDE_TRANSITION_OPEN,
                    android.R.anim.fade_in,
                    android.R.anim.fade_out
            );
        }

        public static void applyCloseTransition(Activity activity) {
            activity.overrideActivityTransition(
                    Activity.OVERRIDE_TRANSITION_CLOSE,
                    android.R.anim.fade_in,
                    android.R.anim.fade_out
            );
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
            GEAR, HISTORY, EDIT, BACK, BELL, PILL, CALENDAR, CLOCK, CHECK, WARNING, SUN, MOON, CHEVRON_DOWN
        }

        private Icon icon;
        private int color;
        private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint gearPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        public MonokaiIconView(Context context, Icon icon, int color) {
            super(context);
            this.icon = icon;
            this.color = color;
            strokePaint.setStyle(Paint.Style.STROKE);
            strokePaint.setStrokeCap(Paint.Cap.ROUND);
            strokePaint.setStrokeJoin(Paint.Join.ROUND);
            fillPaint.setStyle(Paint.Style.FILL);
            gearPaint.setStyle(Paint.Style.STROKE);
            gearPaint.setStrokeCap(Paint.Cap.ROUND);
            gearPaint.setStrokeJoin(Paint.Join.ROUND);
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
            float w = getWidth() - getPaddingLeft() - getPaddingRight();
            float h = getHeight() - getPaddingTop() - getPaddingBottom();
            float s = Math.min(w, h);
            if (s <= 0f) return;
            float cx = getPaddingLeft() + w / 2f;
            float cy = getPaddingTop() + h / 2f;
            float sw = Math.max(1.8f, s * 0.075f);

            strokePaint.setColor(color);
            strokePaint.setStrokeWidth(sw);
            fillPaint.setColor(color);

            switch (icon) {
                case GEAR: {
                    float thinSw = Math.max(1.6f, s * 0.068f);
                    gearPaint.setColor(color);
                    gearPaint.setStrokeWidth(thinSw);
                    gearPaint.setPathEffect(new CornerPathEffect(s * 0.045f));

                    Path hex = new Path();
                    float r = s * 0.36f;
                    for (int i = 0; i < 6; i++) {
                        double ang = Math.toRadians(i * 60.0 - 90.0);
                        float x = cx + (float) Math.cos(ang) * r;
                        float y = cy + (float) Math.sin(ang) * r;
                        if (i == 0) hex.moveTo(x, y);
                        else hex.lineTo(x, y);
                    }
                    hex.close();
                    canvas.drawPath(hex, gearPaint);

                    strokePaint.setStrokeWidth(thinSw);
                    canvas.drawCircle(cx, cy, s * 0.13f, strokePaint);
                    break;
                }
                case HISTORY: {
                    float r = s * 0.33f;
                    RectF oval = new RectF(cx - r, cy - r, cx + r, cy + r);
                    canvas.drawArc(oval, -145f, 305f, false, strokePaint);

                    float arrowX = cx + (float) Math.cos(Math.toRadians(-145.0)) * r;
                    float arrowY = cy + (float) Math.sin(Math.toRadians(-145.0)) * r;
                    float arm = s * 0.13f;
                    canvas.drawLine(arrowX, arrowY, arrowX - arm * 0.25f, arrowY - arm, strokePaint);
                    canvas.drawLine(arrowX, arrowY, arrowX + arm, arrowY - arm * 0.1f, strokePaint);

                    canvas.drawLine(cx, cy, cx, cy - r * 0.52f, strokePaint);
                    canvas.drawLine(cx, cy, cx + r * 0.42f, cy + r * 0.24f, strokePaint);
                    break;
                }
                case EDIT: {
                    float d = s * 0.26f;
                    Path p = new Path();
                    p.moveTo(cx - d, cy + d);
                    p.lineTo(cx - d * 0.85f, cy + d * 0.32f);
                    p.lineTo(cx + d * 0.48f, cy - d);
                    p.lineTo(cx + d, cy - d * 0.48f);
                    p.lineTo(cx - d * 0.32f, cy + d * 0.85f);
                    p.close();
                    strokePaint.setStrokeWidth(Math.max(1.6f, s * 0.07f));
                    canvas.drawPath(p, strokePaint);
                    break;
                }
                case BACK: {
                    float d = s * 0.26f;
                    canvas.drawLine(cx + d, cy, cx - d, cy, strokePaint);
                    canvas.drawLine(cx - d, cy, cx - d * 0.05f, cy - d * 0.88f, strokePaint);
                    canvas.drawLine(cx - d, cy, cx - d * 0.05f, cy + d * 0.88f, strokePaint);
                    break;
                }
                case BELL: {
                    Path p = new Path();
                    p.moveTo(cx - s * 0.28f, cy + s * 0.18f);
                    p.lineTo(cx - s * 0.21f, cy - s * 0.08f);
                    p.quadTo(cx - s * 0.19f, cy - s * 0.32f, cx, cy - s * 0.32f);
                    p.quadTo(cx + s * 0.19f, cy - s * 0.32f, cx + s * 0.21f, cy - s * 0.08f);
                    p.lineTo(cx + s * 0.28f, cy + s * 0.18f);
                    p.close();
                    canvas.drawPath(p, strokePaint);
                    canvas.drawArc(new RectF(cx - s * 0.09f, cy + s * 0.18f, cx + s * 0.09f, cy + s * 0.34f),
                            0, 180, false, strokePaint);
                    break;
                }
                case PILL: {
                    canvas.save();
                    canvas.rotate(-35f, cx, cy);
                    RectF r = new RectF(cx - s * 0.34f, cy - s * 0.16f, cx + s * 0.34f, cy + s * 0.16f);
                    canvas.drawRoundRect(r, s * 0.16f, s * 0.16f, strokePaint);
                    canvas.drawLine(cx, cy - s * 0.16f, cx, cy + s * 0.16f, strokePaint);
                    canvas.restore();
                    break;
                }
                case CALENDAR: {
                    RectF r = new RectF(cx - s * 0.30f, cy - s * 0.26f, cx + s * 0.30f, cy + s * 0.30f);
                    canvas.drawRoundRect(r, s * 0.09f, s * 0.09f, strokePaint);
                    canvas.drawLine(r.left, cy - s * 0.08f, r.right, cy - s * 0.08f, strokePaint);
                    canvas.drawLine(cx - s * 0.15f, cy - s * 0.35f, cx - s * 0.15f, cy - s * 0.19f, strokePaint);
                    canvas.drawLine(cx + s * 0.15f, cy - s * 0.35f, cx + s * 0.15f, cy - s * 0.19f, strokePaint);
                    break;
                }
                case CLOCK: {
                    canvas.drawCircle(cx, cy, s * 0.33f, strokePaint);
                    canvas.drawLine(cx, cy, cx, cy - s * 0.18f, strokePaint);
                    canvas.drawLine(cx, cy, cx + s * 0.14f, cy + s * 0.07f, strokePaint);
                    break;
                }
                case CHECK: {
                    Path p = new Path();
                    p.moveTo(cx - s * 0.26f, cy + s * 0.02f);
                    p.lineTo(cx - s * 0.05f, cy + s * 0.22f);
                    p.lineTo(cx + s * 0.28f, cy - s * 0.20f);
                    canvas.drawPath(p, strokePaint);
                    break;
                }
                case WARNING: {
                    Path p = new Path();
                    p.moveTo(cx, cy - s * 0.30f);
                    p.lineTo(cx + s * 0.32f, cy + s * 0.26f);
                    p.lineTo(cx - s * 0.32f, cy + s * 0.26f);
                    p.close();
                    canvas.drawPath(p, strokePaint);
                    canvas.drawLine(cx, cy - s * 0.08f, cx, cy + s * 0.09f, strokePaint);
                    canvas.drawCircle(cx, cy + s * 0.17f, sw * 0.5f, fillPaint);
                    break;
                }
                case SUN: {
                    canvas.drawCircle(cx, cy, s * 0.17f, strokePaint);
                    for (int i = 0; i < 8; i++) {
                        double ang = Math.toRadians(i * 45.0);
                        float x1 = cx + (float) Math.cos(ang) * (s * 0.27f);
                        float y1 = cy + (float) Math.sin(ang) * (s * 0.27f);
                        float x2 = cx + (float) Math.cos(ang) * (s * 0.37f);
                        float y2 = cy + (float) Math.sin(ang) * (s * 0.37f);
                        canvas.drawLine(x1, y1, x2, y2, strokePaint);
                    }
                    break;
                }
                case MOON: {
                    Path p = new Path();
                    p.addCircle(cx, cy, s * 0.28f, Path.Direction.CW);
                    Path cut = new Path();
                    cut.addCircle(cx + s * 0.14f, cy - s * 0.11f, s * 0.24f, Path.Direction.CW);
                    p.op(cut, Path.Op.DIFFERENCE);
                    canvas.drawPath(p, fillPaint);
                    break;
                }
                case CHEVRON_DOWN: {
                    Path p = new Path();
                    p.moveTo(cx - s * 0.24f, cy - s * 0.09f);
                    p.lineTo(cx, cy + s * 0.15f);
                    p.lineTo(cx + s * 0.24f, cy - s * 0.09f);
                    canvas.drawPath(p, strokePaint);
                    break;
                }
            }
        }
    }

    public static final class MonokaiWidgets {
        private MonokaiWidgets() {}

        public static void applyPressAnimation(View view) {
            view.setOnTouchListener((v, event) -> {
                int action = event.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN) {
                    v.animate()
                            .scaleX(0.965f)
                            .scaleY(0.965f)
                            .setDuration(75L)
                            .setInterpolator(new DecelerateInterpolator())
                            .start();
                } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    v.animate()
                            .scaleX(1f)
                            .scaleY(1f)
                            .setDuration(140L)
                            .setInterpolator(new OvershootInterpolator(1.2f))
                            .start();
                }
                return false;
            });
        }

        public static void animateEnter(View view, long delayMs) {
            float offsetPx = MonokaiTheme.dp(view.getContext(), 10f);
            view.setAlpha(0f);
            view.setTranslationY(offsetPx);
            view.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setStartDelay(delayMs)
                    .setDuration(190L)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
        }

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
            card.setBackground(MonokaiTheme.roundRect(ctx, theme.surface, theme.border, 1f, 18f));
            int p = MonokaiTheme.dp(ctx, 16f);
            card.setPadding(p, p, p, p);
            return card;
        }

        public static MonokaiIconView createTopBarIconButton(
                Context ctx,
                MonokaiTheme theme,
                MonokaiIconView.Icon icon,
                int iconColor,
                String description,
                View.OnClickListener listener
        ) {
            MonokaiIconView btn = new MonokaiIconView(ctx, icon, iconColor);
            int pad = MonokaiTheme.dp(ctx, 9f);
            btn.setPadding(pad, pad, pad, pad);
            btn.setBackground(MonokaiTheme.rippleRoundRect(ctx, theme.dark, theme.surface, theme.border, 1f, 14f));
            btn.setContentDescription(description);
            btn.setClickable(true);
            btn.setFocusable(true);
            applyPressAnimation(btn);
            btn.setOnClickListener(listener);
            return btn;
        }

        public static TextView createButton(Context ctx, String text, int bgColor, int textColor, View.OnClickListener listener) {
            TextView btn = new TextView(ctx);
            btn.setText(text);
            btn.setTextSize(15f);
            btn.setTypeface(Typeface.DEFAULT_BOLD);
            btn.setTextColor(textColor);
            btn.setGravity(Gravity.CENTER);
            btn.setBackground(MonokaiTheme.rippleRoundRect(ctx, bgColor, 0, 0, 14f));
            int px = MonokaiTheme.dp(ctx, 18f);
            int py = MonokaiTheme.dp(ctx, 14f);
            btn.setPadding(px, py, px, py);
            btn.setClickable(true);
            btn.setFocusable(true);
            applyPressAnimation(btn);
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
                    theme.dark,
                    MonokaiTheme.withAlpha(accentColor, 20),
                    MonokaiTheme.withAlpha(accentColor, 140),
                    1.1f,
                    14f
            ));
            int px = MonokaiTheme.dp(ctx, 16f);
            int py = MonokaiTheme.dp(ctx, 12f);
            btn.setPadding(px, py, px, py);
            btn.setClickable(true);
            btn.setFocusable(true);
            applyPressAnimation(btn);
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
                    MonokaiTheme.withAlpha(accentColor, 32),
                    MonokaiTheme.withAlpha(accentColor, 100),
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

        public static View createHorizontalSpacer(Context ctx, float widthDp) {
            View v = new View(ctx);
            v.setLayoutParams(new LinearLayout.LayoutParams(
                    MonokaiTheme.dp(ctx, widthDp), 1));
            return v;
        }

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
            pill.setBackground(MonokaiTheme.roundRect(activity, theme.surfaceElevated, accentColor, 1.4f, 999f));
            int px = MonokaiTheme.dp(activity, 18f);
            int py = MonokaiTheme.dp(activity, 10f);
            pill.setPadding(px, py, px, py);
            pill.setElevation(MonokaiTheme.dp(activity, 8f));
            pill.setAlpha(0f);
            pill.setTranslationY(MonokaiTheme.dp(activity, 14f));
            overlay.addView(pill, pillLp);

            root.addView(overlay, new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            pill.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setDuration(160L)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();

            new Handler(Looper.getMainLooper()).postDelayed(() -> {
                if (overlay.getParent() != null) {
                    pill.animate()
                            .alpha(0f)
                            .translationY(MonokaiTheme.dp(activity, 10f))
                            .setDuration(160L)
                            .withEndAction(() -> {
                                if (overlay.getParent() != null) {
                                    root.removeView(overlay);
                                }
                            })
                            .start();
                }
            }, 2400L);
        }

        public static class MonokaiSwitch extends View {
            private boolean checked;
            private boolean enabledState = true;
            private float thumbProgress;
            private ValueAnimator animator;
            private final MonokaiTheme theme;
            private OnCheckedChangeListener listener;
            private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

            public interface OnCheckedChangeListener {
                void onChanged(boolean checked);
            }

            public MonokaiSwitch(Context ctx, MonokaiTheme theme, boolean initial) {
                super(ctx);
                this.theme = theme;
                this.checked = initial;
                this.thumbProgress = initial ? 1f : 0f;
                setClickable(true);
                setOnClickListener(v -> {
                    if (!enabledState) return;
                    setChecked(!checked, true);
                    if (listener != null) listener.onChanged(checked);
                });
            }

            public void setSwitchEnabled(boolean enabled) {
                this.enabledState = enabled;
                setAlpha(enabled ? 1f : 0.4f);
                invalidate();
            }

            public void setChecked(boolean checked) {
                setChecked(checked, false);
            }

            public void setChecked(boolean checked, boolean animate) {
                this.checked = checked;
                float target = checked ? 1f : 0f;
                if (animator != null) animator.cancel();
                if (!animate) {
                    thumbProgress = target;
                    invalidate();
                    return;
                }
                animator = ValueAnimator.ofFloat(thumbProgress, target);
                animator.setDuration(160L);
                animator.setInterpolator(new DecelerateInterpolator());
                animator.addUpdateListener(a -> {
                    thumbProgress = (float) a.getAnimatedValue();
                    invalidate();
                });
                animator.start();
            }

            public boolean isChecked() {
                return checked;
            }

            public void setOnCheckedChangeListener(OnCheckedChangeListener listener) {
                this.listener = listener;
            }

            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                setMeasuredDimension(MonokaiTheme.dp(getContext(), 52f), MonokaiTheme.dp(getContext(), 30f));
            }

            @Override
            protected void onDraw(Canvas canvas) {
                float w = getWidth();
                float h = getHeight();
                float r = h / 2f;

                int trackColor = blendColors(theme.border, theme.green, thumbProgress);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(trackColor);
                canvas.drawRoundRect(new RectF(0, 0, w, h), r, r, paint);

                float pad = h * 0.14f;
                float thumbR = (h - 2f * pad) / 2f;
                float startCx = pad + thumbR;
                float endCx = w - pad - thumbR;
                float cx = startCx + (endCx - startCx) * thumbProgress;

                paint.setColor(blendColors(theme.textPrimary, theme.textOnAccent, thumbProgress));
                canvas.drawCircle(cx, h / 2f, thumbR, paint);
            }

            private static int blendColors(int from, int to, float ratio) {
                float inv = 1f - ratio;
                int a = Math.round(Color.alpha(from) * inv + Color.alpha(to) * ratio);
                int r = Math.round(Color.red(from) * inv + Color.red(to) * ratio);
                int g = Math.round(Color.green(from) * inv + Color.green(to) * ratio);
                int b = Math.round(Color.blue(from) * inv + Color.blue(to) * ratio);
                return Color.argb(a, r, g, b);
            }
        }

        public static class SegmentedBarView extends View {
            private final int greenColor;
            private final int orangeColor;
            private final int pinkColor;
            private final int emptyColor;
            private int onTime;
            private int delayed;
            private int forgotten;
            private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

            public SegmentedBarView(Context ctx, MonokaiTheme theme, int onTime, int delayed, int forgotten) {
                super(ctx);
                this.greenColor = theme.green;
                this.orangeColor = theme.orange;
                this.pinkColor = theme.pink;
                this.emptyColor = theme.surfaceElevated;
                this.onTime = onTime;
                this.delayed = delayed;
                this.forgotten = forgotten;
            }

            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                int w = MeasureSpec.getSize(widthMeasureSpec);
                int h = MonokaiTheme.dp(getContext(), 10f);
                setMeasuredDimension(w, h);
            }

            @Override
            protected void onDraw(Canvas canvas) {
                float w = getWidth();
                float h = getHeight();
                float r = h / 2f;
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(emptyColor);
                canvas.drawRoundRect(new RectF(0, 0, w, h), r, r, paint);

                int total = onTime + delayed + forgotten;
                if (total <= 0) return;

                Path clip = new Path();
                clip.addRoundRect(new RectF(0, 0, w, h), r, r, Path.Direction.CW);
                canvas.save();
                canvas.clipPath(clip);

                float x = 0f;
                if (onTime > 0) {
                    float seg = (onTime / (float) total) * w;
                    paint.setColor(greenColor);
                    canvas.drawRect(x, 0, x + seg, h, paint);
                    x += seg;
                }
                if (delayed > 0) {
                    float seg = (delayed / (float) total) * w;
                    paint.setColor(orangeColor);
                    canvas.drawRect(x, 0, x + seg, h, paint);
                    x += seg;
                }
                if (forgotten > 0) {
                    paint.setColor(pinkColor);
                    canvas.drawRect(x, 0, w, h, paint);
                }
                canvas.restore();
            }
        }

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
            box.setBackground(MonokaiTheme.rippleRoundRect(activity, theme.dark, theme.surfaceElevated, theme.border, 1f, 12f));
            int px = MonokaiTheme.dp(activity, 14f);
            int py = MonokaiTheme.dp(activity, 12f);
            box.setPadding(px, py, px, py);

            TextView label = createText(activity, selectedText, 14f, theme.textPrimary, true);
            label.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            box.addView(label);

            MonokaiIconView chevron = new MonokaiIconView(activity, MonokaiIconView.Icon.CHEVRON_DOWN, theme.textSecondary);
            int iconSize = MonokaiTheme.dp(activity, 18f);
            box.addView(chevron, new LinearLayout.LayoutParams(iconSize, iconSize));

            applyPressAnimation(box);
            box.setOnClickListener(v -> showModalList(activity, theme, "Selecionar opção", options, idx -> {
                label.setText(options.get(idx));
                onSelected.onSelect(idx);
            }));
            return box;
        }

        public interface OnOptionSelected {
            void onSelect(int index);
        }

        private static void dismissModal(ViewGroup root, FrameLayout backdrop, View card, Runnable after) {
            card.animate().scaleX(0.95f).scaleY(0.95f).alpha(0f).setDuration(120L).start();
            backdrop.animate().alpha(0f).setDuration(130L).withEndAction(() -> {
                if (backdrop.getParent() != null) {
                    root.removeView(backdrop);
                }
                if (after != null) after.run();
            }).start();
        }

        private static void showModalBackdrop(ViewGroup root, FrameLayout backdrop, View card) {
            backdrop.setAlpha(0f);
            card.setScaleX(0.94f);
            card.setScaleY(0.94f);
            card.setAlpha(0f);
            root.addView(backdrop, new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            backdrop.animate().alpha(1f).setDuration(150L).start();
            card.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .alpha(1f)
                    .setDuration(170L)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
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
            backdrop.setBackgroundColor(MonokaiTheme.withAlpha(0xFF000000, 175));
            backdrop.setClickable(true);

            LinearLayout card = createCard(activity, theme);
            card.setBackground(MonokaiTheme.roundRect(activity, theme.surfaceElevated, theme.border, 1f, 20f));
            card.setElevation(MonokaiTheme.dp(activity, 12f));
            FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER
            );
            int m = MonokaiTheme.dp(activity, 24f);
            cardLp.setMargins(m, m, m, m);

            card.addView(createText(activity, title, 16f, theme.textPrimary, true));
            card.addView(createSpacer(activity, 12f));

            for (int i = 0; i < options.size(); i++) {
                final int idx = i;
                TextView opt = createOutlineButton(activity, theme, options.get(i), theme.textPrimary, v ->
                        dismissModal(root, backdrop, card, () -> onSelected.onSelect(idx)));
                LinearLayout.LayoutParams optLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                optLp.bottomMargin = MonokaiTheme.dp(activity, 8f);
                card.addView(opt, optLp);
            }

            TextView cancel = createOutlineButton(activity, theme, "Cancelar", theme.textSecondary,
                    v -> dismissModal(root, backdrop, card, null));
            card.addView(cancel);

            backdrop.setOnClickListener(v -> dismissModal(root, backdrop, card, null));
            backdrop.addView(card, cardLp);
            showModalBackdrop(root, backdrop, card);
        }

        public interface OnTimePicked {
            void onTime(String hhmm);
        }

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
            backdrop.setBackgroundColor(MonokaiTheme.withAlpha(0xFF000000, 185));
            backdrop.setClickable(true);

            LinearLayout card = createCard(activity, theme);
            card.setBackground(MonokaiTheme.roundRect(activity, theme.surfaceElevated, theme.border, 1f, 22f));
            card.setElevation(MonokaiTheme.dp(activity, 14f));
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
                    activity, String.format(Locale.US, "%02d", hour[0]), 40f, theme.pink, true);
            hourDisplay.setGravity(Gravity.CENTER);
            final TextView minDisplay = createText(
                    activity, String.format(Locale.US, "%02d", min[0]), 40f, theme.pink, true);
            minDisplay.setGravity(Gravity.CENTER);

            Runnable syncDisplays = () -> {
                hourDisplay.setText(String.format(Locale.US, "%02d", hour[0]));
                minDisplay.setText(String.format(Locale.US, "%02d", min[0]));
            };

            LinearLayout pickerRow = new LinearLayout(activity);
            pickerRow.setOrientation(LinearLayout.HORIZONTAL);
            pickerRow.setGravity(Gravity.CENTER);

            int arrowW = MonokaiTheme.dp(activity, 80f);

            LinearLayout hourCol = new LinearLayout(activity);
            hourCol.setOrientation(LinearLayout.VERTICAL);
            hourCol.setGravity(Gravity.CENTER);
            hourCol.addView(createText(activity, "Hora", 12f, theme.textSecondary, true));
            hourCol.addView(createSpacer(activity, 6f));

            TextView hourUp = createOutlineButton(activity, theme, "▲", theme.textPrimary, v -> {
                hour[0] = (hour[0] + 1) % 24;
                syncDisplays.run();
            });
            hourUp.setTextSize(17f);
            hourCol.addView(hourUp, new LinearLayout.LayoutParams(arrowW, ViewGroup.LayoutParams.WRAP_CONTENT));

            hourDisplay.setPadding(0, MonokaiTheme.dp(activity, 8f), 0, MonokaiTheme.dp(activity, 8f));
            hourCol.addView(hourDisplay, new LinearLayout.LayoutParams(arrowW, ViewGroup.LayoutParams.WRAP_CONTENT));

            TextView hourDown = createOutlineButton(activity, theme, "▼", theme.textPrimary, v -> {
                hour[0] = (hour[0] + 23) % 24;
                syncDisplays.run();
            });
            hourDown.setTextSize(17f);
            hourCol.addView(hourDown, new LinearLayout.LayoutParams(arrowW, ViewGroup.LayoutParams.WRAP_CONTENT));

            TextView colonTv = createText(activity, ":", 34f, theme.textSecondary, true);
            colonTv.setGravity(Gravity.CENTER);
            int colonPad = MonokaiTheme.dp(activity, 14f);
            colonTv.setPadding(colonPad, MonokaiTheme.dp(activity, 18f), colonPad, 0);

            LinearLayout minCol = new LinearLayout(activity);
            minCol.setOrientation(LinearLayout.VERTICAL);
            minCol.setGravity(Gravity.CENTER);
            minCol.addView(createText(activity, "Minuto", 12f, theme.textSecondary, true));
            minCol.addView(createSpacer(activity, 6f));

            TextView minUp = createOutlineButton(activity, theme, "▲", theme.textPrimary, v -> {
                min[0] = (min[0] + 1) % 60;
                syncDisplays.run();
            });
            minUp.setTextSize(17f);
            minCol.addView(minUp, new LinearLayout.LayoutParams(arrowW, ViewGroup.LayoutParams.WRAP_CONTENT));

            minDisplay.setPadding(0, MonokaiTheme.dp(activity, 8f), 0, MonokaiTheme.dp(activity, 8f));
            minCol.addView(minDisplay, new LinearLayout.LayoutParams(arrowW, ViewGroup.LayoutParams.WRAP_CONTENT));

            TextView minDown = createOutlineButton(activity, theme, "▼", theme.textPrimary, v -> {
                min[0] = (min[0] + 59) % 60;
                syncDisplays.run();
            });
            minDown.setTextSize(17f);
            minCol.addView(minDown, new LinearLayout.LayoutParams(arrowW, ViewGroup.LayoutParams.WRAP_CONTENT));

            pickerRow.addView(hourCol);
            pickerRow.addView(colonTv);
            pickerRow.addView(minCol);
            card.addView(pickerRow);
            card.addView(createSpacer(activity, 16f));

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
                chip.setTextSize(12f);
                chip.setPadding(MonokaiTheme.dp(activity, 6f), MonokaiTheme.dp(activity, 9f),
                        MonokaiTheme.dp(activity, 6f), MonokaiTheme.dp(activity, 9f));
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                clp.setMargins(MonokaiTheme.dp(activity, 3f), 0, MonokaiTheme.dp(activity, 3f), 0);
                presets.addView(chip, clp);
            }
            card.addView(presets);
            card.addView(createSpacer(activity, 16f));

            LinearLayout actions = new LinearLayout(activity);
            actions.setOrientation(LinearLayout.HORIZONTAL);
            TextView cancelBtn = createOutlineButton(activity, theme, "Cancelar", theme.textSecondary,
                    v -> dismissModal(root, backdrop, card, null));
            TextView confirmBtn = createButton(activity, "Confirmar", theme.green, theme.textOnAccent, v ->
                    dismissModal(root, backdrop, card, () -> callback.onTime(CycleHelper.formatTime(hour[0], min[0]))));
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            alp.setMargins(MonokaiTheme.dp(activity, 4f), 0, MonokaiTheme.dp(activity, 4f), 0);
            actions.addView(cancelBtn, alp);
            actions.addView(confirmBtn, alp);
            card.addView(actions);

            backdrop.setOnClickListener(v -> dismissModal(root, backdrop, card, null));
            backdrop.addView(card, cardLp);
            showModalBackdrop(root, backdrop, card);
        }

        public static void showEditEntryModal(
                Activity activity,
                MonokaiTheme theme,
                CicloConfig cfg,
                PillLogEntry entry,
                Runnable onUpdated
        ) {
            if (entry == null || CycleHelper.isEntryPauseDay(cfg, entry)) return;
            String brDate = CycleHelper.formatBrDate(entry.date);
            if (PillLogEntry.STATUS_TAKEN.equals(entry.status)) {
                String initial = (entry.takenTime != null && !entry.takenTime.isEmpty())
                        ? entry.takenTime
                        : (entry.expectedTime != null && !entry.expectedTime.isEmpty() ? entry.expectedTime : cfg.usualTime);
                showTimePickerModal(
                        activity,
                        theme,
                        "Editar horário de " + brDate,
                        initial,
                        newTime -> {
                            String expected = (entry.expectedTime != null && !entry.expectedTime.isEmpty())
                                    ? entry.expectedTime
                                    : cfg.usualTime;
                            int delay = CycleHelper.computeDelayMinutes(expected, newTime);
                            entry.takenTime = newTime;
                            entry.expectedTime = expected;
                            entry.delayMinutes = delay;
                            entry.status = PillLogEntry.STATUS_TAKEN;
                            cfg.upsertEntry(entry);
                            CicloStorage.save(activity, cfg);
                            if (LocalDate.now().format(CycleHelper.DATE_FMT).equals(entry.date)) {
                                AlarmScheduler.scheduleNextAlarm(activity);
                            }
                            showToast(activity, theme, "Horário atualizado para " + newTime, theme.green);
                            if (onUpdated != null) onUpdated.run();
                        }
                );
            } else if (PillLogEntry.STATUS_FORGOTTEN.equals(entry.status)) {
                showModalList(
                        activity,
                        theme,
                        "Registro de " + brDate,
                        Arrays.asList("Marcar como tomada (escolher horário)"),
                        idx -> {
                            String initial = (entry.expectedTime != null && !entry.expectedTime.isEmpty())
                                    ? entry.expectedTime
                                    : cfg.usualTime;
                            showTimePickerModal(
                                    activity,
                                    theme,
                                    "Que horas você tomou em " + brDate + "?",
                                    initial,
                                    newTime -> {
                                        String expected = (entry.expectedTime != null && !entry.expectedTime.isEmpty())
                                                ? entry.expectedTime
                                                : cfg.usualTime;
                                        int delay = CycleHelper.computeDelayMinutes(expected, newTime);
                                        entry.status = PillLogEntry.STATUS_TAKEN;
                                        entry.takenTime = newTime;
                                        entry.expectedTime = expected;
                                        entry.delayMinutes = delay;
                                        cfg.upsertEntry(entry);
                                        CicloStorage.save(activity, cfg);
                                        AlarmScheduler.scheduleNextAlarm(activity);
                                        showToast(activity, theme, "Dose registrada às " + newTime, theme.green);
                                        if (onUpdated != null) onUpdated.run();
                                    }
                            );
                        }
                );
            }
        }

        public static LinearLayout createHistoryEntryCard(
                Activity activity,
                MonokaiTheme theme,
                CicloConfig cfg,
                PillLogEntry e,
                String todayStr,
                String yesterdayStr,
                Runnable onUpdated
        ) {
            LinearLayout item = createCard(activity, theme);
            boolean isPause = CycleHelper.isEntryPauseDay(cfg, e);
            boolean editable = !isPause && (PillLogEntry.STATUS_TAKEN.equals(e.status)
                    || PillLogEntry.STATUS_FORGOTTEN.equals(e.status));
            if (editable) {
                item.setBackground(MonokaiTheme.rippleRoundRect(
                        activity, theme.dark, theme.surface, theme.border, 1f, 16f));
                item.setClickable(true);
                item.setFocusable(true);
                applyPressAnimation(item);
                item.setOnClickListener(v -> showEditEntryModal(activity, theme, cfg, e, onUpdated));
            } else {
                item.setBackground(MonokaiTheme.roundRect(activity, theme.surface, theme.border, 1f, 16f));
            }

            LinearLayout topRow = new LinearLayout(activity);
            topRow.setOrientation(LinearLayout.HORIZONTAL);
            topRow.setGravity(Gravity.CENTER_VERTICAL);

            String dateLabel = CycleHelper.formatBrDate(e.date);
            if (todayStr.equals(e.date)) dateLabel += " • Hoje";
            else if (yesterdayStr.equals(e.date)) dateLabel += " • Ontem";

            TextView dateTv = createText(activity, dateLabel, 14f, theme.textPrimary, true);
            dateTv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            topRow.addView(dateTv);

            TextView badge;
            if (isPause) {
                badge = createBadge(activity, "Pausa", theme.textSecondary);
            } else if (PillLogEntry.STATUS_FORGOTTEN.equals(e.status)) {
                badge = createBadge(activity, "Esquecido", theme.pink);
            } else if (e.delayMinutes > 0) {
                badge = createBadge(activity, "Atrasado", theme.orange);
            } else {
                badge = createBadge(activity, "No horário", theme.green);
            }
            topRow.addView(badge);
            item.addView(topRow);

            item.addView(createSpacer(activity, 6f));

            if (isPause) {
                item.addView(createText(
                        activity, "Semana de pausa — sem cobrança de dose ou atraso", 13f, theme.textSecondary, false));
            } else if (PillLogEntry.STATUS_TAKEN.equals(e.status)) {
                String line = "Tomado às " + e.takenTime + " (habitual: " + e.expectedTime + ")";
                item.addView(createText(activity, line, 13f, theme.textSecondary, false));

                if (e.delayMinutes > 0) {
                    item.addView(createSpacer(activity, 4f));
                    item.addView(createText(
                            activity, "Tempo de atraso: " + CycleHelper.formatDelay(e.delayMinutes),
                            13f, theme.orange, true));
                } else {
                    int earlyMin = CycleHelper.computeEarlyMinutes(e.expectedTime, e.takenTime);
                    if (earlyMin > 0) {
                        item.addView(createSpacer(activity, 4f));
                        item.addView(createText(
                                activity, "Tomado " + CycleHelper.formatEarly(earlyMin) + " do habitual",
                                12f, theme.cyan, false));
                    }
                }

                LinearLayout hintRow = new LinearLayout(activity);
                hintRow.setOrientation(LinearLayout.HORIZONTAL);
                hintRow.setGravity(Gravity.CENTER_VERTICAL);
                LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                hlp.topMargin = MonokaiTheme.dp(activity, 8f);
                MonokaiIconView editIcon = new MonokaiIconView(activity, MonokaiIconView.Icon.EDIT, theme.textSecondary);
                int es = MonokaiTheme.dp(activity, 13f);
                hintRow.addView(editIcon, new LinearLayout.LayoutParams(es, es));
                TextView hintTv = createText(activity, "Toque para editar o horário", 11f, theme.textSecondary, false);
                LinearLayout.LayoutParams htlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                htlp.leftMargin = MonokaiTheme.dp(activity, 5f);
                hintRow.addView(hintTv, htlp);
                item.addView(hintRow, hlp);
            } else {
                item.addView(createText(
                        activity, "Dose não registrada neste dia (horário previsto: " + e.expectedTime + ")",
                        13f, theme.pink, false));
                item.addView(createSpacer(activity, 6f));
                item.addView(createText(activity, "Toque para registrar horário", 11f, theme.textSecondary, false));
            }

            return item;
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
        private CicloConfig pauseRefConfig;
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
            setBackground(MonokaiTheme.roundRect(context, theme.surfaceElevated, theme.border, 1f, 14f));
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

        public void setForgottenRange(LocalDate startDate, Set<String> initialForgotten, CicloConfig pauseRefConfig) {
            this.minForgottenDate = startDate;
            this.maxForgottenDate = LocalDate.now().minusDays(1);
            this.pauseRefConfig = pauseRefConfig;
            this.forgottenDates.clear();
            if (initialForgotten != null) {
                for (String iso : initialForgotten) {
                    LocalDate d = CycleHelper.parseDate(iso);
                    if (d != null && (pauseRefConfig == null || !CycleHelper.isPauseDay(pauseRefConfig, d))) {
                        this.forgottenDates.add(iso);
                    }
                }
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
            monthLabel.setText(CycleHelper.formatMonthYear(currentMonth));

            gridContainer.removeAllViews();

            LocalDate firstOfMonth = currentMonth.atDay(1);
            int dayOfWeekSun0 = firstOfMonth.getDayOfWeek().getValue() % 7;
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
                        boolean isPauseCell = !isDisabled && pauseRefConfig != null
                                && CycleHelper.isPauseDay(pauseRefConfig, cellDate);
                        if (isPauseCell) {
                            isDisabled = true;
                            fillColor = MonokaiTheme.withAlpha(theme.border, 70);
                            textColor = theme.textSecondary;
                        } else if (isDisabled) {
                            textColor = MonokaiTheme.withAlpha(theme.textSecondary, 80);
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
        private boolean isTest = false;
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

            isTest = getIntent() != null && getIntent().getBooleanExtra(AlarmForegroundService.EXTRA_IS_TEST, false);
            cfg = CicloStorage.load(this);
            theme = MonokaiTheme.of(cfg.darkTheme);
            buildUi();
        }

        @Override
        protected void onNewIntent(Intent intent) {
            super.onNewIntent(intent);
            setIntent(intent);
            isTest = intent != null && intent.getBooleanExtra(AlarmForegroundService.EXTRA_IS_TEST, false);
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

            if (isTest) {
                TextView badge = MonokaiWidgets.createBadge(this, "MODO DE TESTE", theme.cyan);
                rootContainer.addView(badge);
                rootContainer.addView(MonokaiWidgets.createSpacer(this, 12f));
            }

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

            String sub = isTest
                    ? "Teste de alarme — não altera seu registro nem o histórico"
                    : (cfg.snoozeCount >= 3
                    ? "Você já adiou " + cfg.snoozeCount + "x. Para adiar novamente, resolva o cálculo abaixo ou confirme que já tomou."
                    : (cfg.snoozeCount > 0
                    ? "Adiamento " + cfg.snoozeCount + " de 3 • Lembrete de 10 minutos"
                    : "Confirme se você já tomou o anticoncepcional hoje"));
            TextView subTv = MonokaiWidgets.createText(this, sub, 14f, theme.textSecondary, false);
            subTv.setGravity(Gravity.CENTER);
            rootContainer.addView(subTv);

            rootContainer.addView(MonokaiWidgets.createSpacer(this, 32f));

            TextView yesBtn = MonokaiWidgets.createButton(
                    this,
                    isTest ? "Encerrar teste (simular tomado)" : "Sim, já tomei o anticoncepcional",
                    theme.green,
                    theme.textOnAccent,
                    v -> {
                        if (isTest) {
                            AlarmScheduler.stopAlarmService(this);
                        } else {
                            AlarmScheduler.markTakenToday(this);
                        }
                        finish();
                    }
            );
            LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            btnLp.bottomMargin = MonokaiTheme.dp(this, 14f);
            rootContainer.addView(yesBtn, btnLp);

            TextView noBtn = MonokaiWidgets.createOutlineButton(
                    this,
                    theme,
                    isTest ? "Encerrar teste (simular adiar)" : "Não, vou tomar daqui a pouco (10 min)",
                    theme.textPrimary,
                    v -> {
                        if (isTest) {
                            AlarmScheduler.stopAlarmService(this);
                            finish();
                        } else if (cfg.snoozeCount >= 3) {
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

            MonokaiWidgets.animateEnter(rootContainer, 0L);
        }

        private void showMathChallenge() {
            if (isTest) {
                AlarmScheduler.stopAlarmService(this);
                finish();
                return;
            }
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
                                    if (isTest) {
                                        AlarmScheduler.stopAlarmService(this);
                                    } else {
                                        AlarmScheduler.snooze10Minutes(this);
                                    }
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
            MonokaiWidgets.animateEnter(mathContainer, 0L);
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
        private static final int STEP_START_DATE_CONFIRM = 8;
        private static final int STEP_RETURNING_USER = 9;
        private static final int REQ_IMPORT_BACKUP = 3001;

        private MonokaiTheme theme;
        private CicloConfig cfg;
        private int currentStep = STEP_PERMISSIONS;
        private boolean midCycleMode = false;
        private boolean editedStartManually = false;
        private String pendingImportJson = null;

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
            if (pendingImportJson != null) {
                String raw = pendingImportJson;
                pendingImportJson = null;
                importBackupAndFinish(raw);
                return;
            }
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
                case STEP_RETURNING_USER:
                    stepBadge.setText("Boas-vindas");
                    renderReturningUserStep();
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
                case STEP_START_DATE_CONFIRM:
                    stepBadge.setText("Confirmar início");
                    renderStartDateConfirmStep();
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
            MonokaiWidgets.animateEnter(contentContainer, 0L);
        }

        private void renderPermissionsStep() {
            LinearLayout card = MonokaiWidgets.createCard(this, theme);
            card.addView(MonokaiWidgets.createText(this, "Garantias de Alarme e Notificações", 16f, theme.textPrimary, true));
            card.addView(MonokaiWidgets.createSpacer(this, 6f));
            card.addView(MonokaiWidgets.createText(this,
                    "Para receber o lembrete 3h antes e o alarme no horário exato mesmo com a tela bloqueada, ative as permissões abaixo:",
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
                        currentStep = STEP_RETURNING_USER;
                        renderStep();
                    }));
        }

        private void renderReturningUserStep() {
            LinearLayout card = MonokaiWidgets.createCard(this, theme);
            card.addView(MonokaiWidgets.createText(this, "Você já utilizou o Ciclo 21 antes?", 17f, theme.textPrimary, true));
            card.addView(MonokaiWidgets.createSpacer(this, 8f));
            card.addView(MonokaiWidgets.createText(this,
                    "Se for a sua primeira vez, continue a configuração inicial. Se já usou o app, importe um backup JSON para restaurar seus dados e pular o restante do setup.",
                    13f, theme.textSecondary, false));
            card.addView(MonokaiWidgets.createSpacer(this, 16f));

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = MonokaiTheme.dp(this, 12f);

            TextView firstTimeBtn = MonokaiWidgets.createButton(
                    this, "É minha primeira vez", theme.green, theme.textOnAccent, v -> {
                        currentStep = STEP_MODE;
                        renderStep();
                    });
            card.addView(firstTimeBtn, lp);

            TextView importBtn = MonokaiWidgets.createOutlineButton(
                    this, theme, "Importar backup JSON", theme.cyan, v -> startImportBackupJson());
            card.addView(importBtn, lp);

            contentContainer.addView(card);
            addBackButton(STEP_PERMISSIONS);
        }

        private void startImportBackupJson() {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("*/*");
            startActivityForResult(intent, REQ_IMPORT_BACKUP);
        }

        @Override
        protected void onActivityResult(int requestCode, int resultCode, Intent data) {
            super.onActivityResult(requestCode, resultCode, data);
            if (requestCode != REQ_IMPORT_BACKUP || resultCode != RESULT_OK || data == null || data.getData() == null) {
                return;
            }
            Uri uri = data.getData();
            try (InputStream is = getContentResolver().openInputStream(uri)) {
                if (is == null) {
                    MonokaiWidgets.showToast(this, theme, "Erro ao ler arquivo JSON", theme.pink);
                    return;
                }
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int n;
                while ((n = is.read(buf)) != -1) {
                    bos.write(buf, 0, n);
                }
                pendingImportJson = bos.toString(StandardCharsets.UTF_8.name());
            } catch (Exception e) {
                MonokaiWidgets.showToast(this, theme, "Erro ao ler arquivo JSON", theme.pink);
            }
        }

        private void importBackupAndFinish(String raw) {
            boolean looksValid = false;
            try {
                JSONObject obj = new JSONObject(raw);
                looksValid = obj.has("config")
                        || obj.has("history")
                        || obj.has("startDate")
                        || obj.has("usualTime")
                        || obj.has("setupCompleted");
            } catch (Exception ignored) {
            }

            CicloConfig imported = looksValid ? CicloStorage.fromJson(raw) : null;
            if (imported == null) {
                MonokaiWidgets.showToast(this, theme, "Arquivo JSON inválido", theme.pink);
                return;
            }

            imported.setupCompleted = true;
            if (imported.startDate == null || imported.startDate.isEmpty()) {
                imported.startDate = LocalDate.now().format(CycleHelper.DATE_FMT);
            }
            CycleHelper.syncPauseDaysInHistory(imported);
            CicloStorage.save(this, imported);
            AlarmScheduler.scheduleNextAlarm(this);
            MonokaiWidgets.showToast(this, theme, "Backup importado com sucesso!", theme.green);

            Intent intent = new Intent(this, MainActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
            MonokaiTheme.applyOpenTransition(this);
            finish();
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
            addBackButton(STEP_RETURNING_USER);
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
                        editedStartManually = false;
                        chosenStartDate = LocalDate.now();
                        currentStep = STEP_START_DATE;
                        renderStep();
                    }), lp);

            card.addView(MonokaiWidgets.createOutlineButton(
                    this, theme, "Já estou no meio do uso do anticoncepcional", theme.textPrimary, v -> {
                        midCycleMode = true;
                        editedStartManually = false;
                        if (!cfg.continuousMode && chosenPauseWeekStart != null) {
                            chosenStartDate = CycleHelper.estimateStartDateFromPauseWeek(
                                    chosenPauseWeekStart, LocalDate.now());
                            currentStep = STEP_START_DATE_CONFIRM;
                        } else {
                            chosenStartDate = LocalDate.now().minusDays(7);
                            currentStep = STEP_START_DATE;
                        }
                        renderStep();
                    }), lp);

            contentContainer.addView(card);
            addBackButton(cfg.continuousMode ? STEP_MODE : STEP_PAUSE_WEEK);
        }

        private CicloConfig buildDraftConfig() {
            CicloConfig draft = new CicloConfig();
            draft.continuousMode = cfg.continuousMode;
            draft.startDate = chosenStartDate != null ? chosenStartDate.format(CycleHelper.DATE_FMT) : "";
            draft.pauseWeekStartDate = (!cfg.continuousMode && chosenPauseWeekStart != null)
                    ? chosenPauseWeekStart.format(CycleHelper.DATE_FMT) : "";
            draft.usualTime = usualTime;
            return draft;
        }

        private int nextStepAfterStartDate() {
            if (!midCycleMode) return STEP_USUAL_TIME;
            if (CycleHelper.isPauseDay(buildDraftConfig(), LocalDate.now())) {
                return STEP_USUAL_TIME;
            }
            return STEP_TODAY_STATUS;
        }

        private void renderStartDateConfirmStep() {
            LinearLayout card = MonokaiWidgets.createCard(this, theme);
            card.addView(MonokaiWidgets.createText(this, "Data prevista de início", 17f, theme.textPrimary, true));
            card.addView(MonokaiWidgets.createSpacer(this, 6f));

            String startBr = chosenStartDate.format(CycleHelper.BR_DATE_FMT);
            String activeEndBr = chosenStartDate.plusDays(20).format(CycleHelper.BR_DATE_FMT);
            String pauseStartBr = chosenStartDate.plusDays(21).format(CycleHelper.BR_DATE_FMT);
            String pauseEndBr = chosenStartDate.plusDays(27).format(CycleHelper.BR_DATE_FMT);

            long daysAgo = ChronoUnit.DAYS.between(chosenStartDate, LocalDate.now());
            String daysLabel = daysAgo == 0
                    ? "Hoje"
                    : (daysAgo == 1 ? "Há 1 dia" : "Há " + daysAgo + " dias");

            card.addView(MonokaiWidgets.createText(
                    this,
                    "Com base na semana de pausa selecionada, calculamos o dia em que você deve ter começado esta cartela:",
                    13f, theme.textSecondary, false));
            card.addView(MonokaiWidgets.createSpacer(this, 14f));

            LinearLayout highlight = new LinearLayout(this);
            highlight.setOrientation(LinearLayout.VERTICAL);
            highlight.setGravity(Gravity.CENTER);
            highlight.setBackground(MonokaiTheme.roundRect(
                    this,
                    MonokaiTheme.withAlpha(theme.green, 22),
                    MonokaiTheme.withAlpha(theme.green, 100),
                    1.2f,
                    16f
            ));
            int hp = MonokaiTheme.dp(this, 16f);
            highlight.setPadding(hp, hp, hp, hp);
            highlight.addView(MonokaiWidgets.createText(this, startBr, 28f, theme.green, true));
            highlight.addView(MonokaiWidgets.createSpacer(this, 4f));
            highlight.addView(MonokaiWidgets.createText(this, daysLabel, 12f, theme.cyan, true));
            card.addView(highlight);
            card.addView(MonokaiWidgets.createSpacer(this, 12f));

            LinearLayout cycleInfo = new LinearLayout(this);
            cycleInfo.setOrientation(LinearLayout.VERTICAL);
            cycleInfo.setBackground(MonokaiTheme.roundRect(
                    this, theme.surfaceElevated, theme.border, 1f, 12f));
            int cip = MonokaiTheme.dp(this, 12f);
            cycleInfo.setPadding(cip, cip, cip, cip);
            cycleInfo.addView(MonokaiWidgets.createText(
                    this, "Cartela (21 dias): " + startBr + " até " + activeEndBr,
                    12f, theme.textPrimary, false));
            cycleInfo.addView(MonokaiWidgets.createSpacer(this, 4f));
            cycleInfo.addView(MonokaiWidgets.createText(
                    this, "Pausa (7 dias): " + pauseStartBr + " até " + pauseEndBr,
                    12f, theme.pink, false));
            card.addView(cycleInfo);
            card.addView(MonokaiWidgets.createSpacer(this, 14f));

            card.addView(MonokaiWidgets.createText(
                    this, "Essa data de início está correta?", 14f, theme.textPrimary, true));
            card.addView(MonokaiWidgets.createSpacer(this, 12f));

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = MonokaiTheme.dp(this, 10f);

            card.addView(MonokaiWidgets.createButton(
                    this, "Sim, a data está correta", theme.green, theme.textOnAccent, v -> {
                        editedStartManually = false;
                        if (chosenStartDate.isBefore(LocalDate.now())) {
                            currentStep = STEP_FORGOTTEN_DAYS;
                        } else {
                            currentStep = nextStepAfterStartDate();
                        }
                        renderStep();
                    }), lp);

            card.addView(MonokaiWidgets.createOutlineButton(
                    this, theme, "Não, editar manualmente no calendário", theme.orange, v -> {
                        editedStartManually = true;
                        currentStep = STEP_START_DATE;
                        renderStep();
                    }), lp);

            contentContainer.addView(card);
            addBackButton(STEP_START_TYPE);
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
                        } else {
                            currentStep = nextStepAfterStartDate();
                        }
                        renderStep();
                    }));
            addBackButton((midCycleMode && !cfg.continuousMode) ? STEP_START_DATE_CONFIRM : STEP_START_TYPE);
        }

        private void renderForgottenDaysStep() {
            LinearLayout card = MonokaiWidgets.createCard(this, theme);
            card.addView(MonokaiWidgets.createText(this, "Esqueceu algum dia desde o início?", 17f, theme.textPrimary, true));
            card.addView(MonokaiWidgets.createSpacer(this, 6f));
            card.addView(MonokaiWidgets.createText(this,
                    "Toque nos dias em que você esqueceu de tomar (verde = tomado, rosa = esquecido, cinza = pausa). Se não esqueceu nenhum, apenas avance.",
                    13f, theme.textSecondary, false));
            card.addView(MonokaiWidgets.createSpacer(this, 12f));

            CicloConfig draft = buildDraftConfig();
            MonokaiCalendarView cal = new MonokaiCalendarView(this, theme, MonokaiCalendarView.Mode.FORGOTTEN_DAYS);
            cal.setForgottenRange(chosenStartDate, chosenForgotten, draft);
            chosenForgotten = cal.getForgottenDates();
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
                        currentStep = CycleHelper.isPauseDay(draft, LocalDate.now())
                                ? STEP_USUAL_TIME : STEP_TODAY_STATUS;
                        renderStep();
                    }));
            addBackButton((midCycleMode && !cfg.continuousMode && !editedStartManually)
                    ? STEP_START_DATE_CONFIRM : STEP_START_DATE);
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
            MonokaiWidgets.animateEnter(contentContainer, 0L);
        }

        private void renderUsualTimeStep() {
            LinearLayout card = MonokaiWidgets.createCard(this, theme);
            card.addView(MonokaiWidgets.createText(this, "Horário do lembrete diário", 17f, theme.textPrimary, true));
            card.addView(MonokaiWidgets.createSpacer(this, 8f));
            card.addView(MonokaiWidgets.createText(this,
                    "Defina o horário da pílula. Enviaremos uma notificação cerca de 3 horas antes e o alarme no horário exato.",
                    13f, theme.textSecondary, false));
            card.addView(MonokaiWidgets.createSpacer(this, 16f));

            TextView preHint = MonokaiWidgets.createText(
                    this,
                    "Lembrete prévio (3h antes): " + CycleHelper.getPreReminderTimeLabel(usualTime),
                    13f, theme.cyan, true);

            TextView timeBtn = MonokaiWidgets.createOutlineButton(
                    this, theme, "Horário selecionado: " + usualTime + " (toque para alterar)", theme.textPrimary, null);
            timeBtn.setOnClickListener(v -> MonokaiWidgets.showTimePickerModal(
                    this, theme, "Horário do alarme", usualTime, hhmm -> {
                        usualTime = hhmm;
                        timeBtn.setText("Horário selecionado: " + usualTime + " (toque para alterar)");
                        preHint.setText("Lembrete prévio (3h antes): " + CycleHelper.getPreReminderTimeLabel(usualTime));
                    }));
            card.addView(timeBtn);
            card.addView(MonokaiWidgets.createSpacer(this, 10f));
            card.addView(preHint);
            card.addView(MonokaiWidgets.createSpacer(this, 18f));

            card.addView(MonokaiWidgets.createButton(
                    this, "Concluir configuração", theme.green, theme.textOnAccent, v -> finishSetupAndSave()));

            contentContainer.addView(card);
            int backTarget = STEP_START_DATE;
            if (midCycleMode) {
                if (!CycleHelper.isPauseDay(buildDraftConfig(), LocalDate.now())) {
                    backTarget = STEP_TODAY_STATUS;
                } else if (chosenStartDate.isBefore(LocalDate.now())) {
                    backTarget = STEP_FORGOTTEN_DAYS;
                } else if (!cfg.continuousMode && !editedStartManually) {
                    backTarget = STEP_START_DATE_CONFIRM;
                }
            }
            addBackButton(backTarget);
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
            cfg.alertsEnabled = true;
            cfg.preReminderEnabled = true;
            cfg.snoozeCount = 0;
            cfg.snoozeUntilMillis = 0L;

            String todayStr = LocalDate.now().format(CycleHelper.DATE_FMT);
            if (midCycleMode) {
                CycleHelper.populatePastHistoryFromSetup(cfg, chosenStartDate, chosenForgotten);
                if (CycleHelper.isPauseDay(cfg, LocalDate.now())) {
                    cfg.upsertEntry(new PillLogEntry(
                            todayStr, PillLogEntry.STATUS_PAUSE, "", "", 0));
                    cfg.todayOverrideDate = "";
                    cfg.todayOverrideTime = "";
                } else if (tookToday) {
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
            CycleHelper.syncPauseDaysInHistory(cfg);

            CicloStorage.save(this, cfg);
            AlarmScheduler.scheduleNextAlarm(this);

            Intent intent = new Intent(this, MainActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
            MonokaiTheme.applyOpenTransition(this);
            finish();
        }
    }

    public static class MainActivity extends Activity {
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
            if (!cfg.setupCompleted) {
                startActivity(new Intent(this, SetupActivity.class));
                finish();
                return;
            }
            theme = MonokaiTheme.of(cfg.darkTheme);
            buildUi();
        }

        private void openHistory() {
            startActivity(new Intent(this, HistoryActivity.class));
            MonokaiTheme.applyOpenTransition(this);
        }

        private void openSettings() {
            startActivity(new Intent(this, SettingsActivity.class));
            MonokaiTheme.applyOpenTransition(this);
        }

        private void buildUi() {
            ScrollView scroll = new ScrollView(this);
            scroll.setFillViewport(true);

            LinearLayout root = new LinearLayout(this);
            root.setOrientation(LinearLayout.VERTICAL);
            int p = MonokaiTheme.dp(this, 18f);
            root.setPadding(p, p, p, p);

            LinearLayout topBar = new LinearLayout(this);
            topBar.setOrientation(LinearLayout.HORIZONTAL);
            topBar.setGravity(Gravity.CENTER_VERTICAL);

            int iconBtnBox = MonokaiTheme.dp(this, 42f);
            MonokaiIconView historyBtn = MonokaiWidgets.createTopBarIconButton(
                    this, theme, MonokaiIconView.Icon.HISTORY, theme.textPrimary, "Histórico",
                    v -> openHistory());
            topBar.addView(historyBtn, new LinearLayout.LayoutParams(iconBtnBox, iconBtnBox));

            LinearLayout centerBrand = new LinearLayout(this);
            centerBrand.setOrientation(LinearLayout.HORIZONTAL);
            centerBrand.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams cblp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            cblp.leftMargin = MonokaiTheme.dp(this, 8f);
            cblp.rightMargin = MonokaiTheme.dp(this, 8f);

            MonokaiIconView pillIcon = new MonokaiIconView(this, MonokaiIconView.Icon.PILL, theme.pink);
            int pillSize = MonokaiTheme.dp(this, 24f);
            centerBrand.addView(pillIcon, new LinearLayout.LayoutParams(pillSize, pillSize));

            LinearLayout titleCol = new LinearLayout(this);
            titleCol.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tlp.leftMargin = MonokaiTheme.dp(this, 8f);
            titleCol.addView(MonokaiWidgets.createText(this, "Ciclo 21", 20f, theme.textPrimary, true));
            String statusLabel = CycleHelper.getCycleStatusLabel(cfg, LocalDate.now());
            titleCol.addView(MonokaiWidgets.createText(this, statusLabel, 12f, theme.textSecondary, true));
            centerBrand.addView(titleCol, tlp);
            topBar.addView(centerBrand, cblp);

            MonokaiIconView gearBtn = MonokaiWidgets.createTopBarIconButton(
                    this, theme, MonokaiIconView.Icon.GEAR, theme.textPrimary, "Configurações",
                    v -> openSettings());
            topBar.addView(gearBtn, new LinearLayout.LayoutParams(iconBtnBox, iconBtnBox));

            root.addView(topBar);
            root.addView(MonokaiWidgets.createSpacer(this, 16f));

            if (cfg.alertsEnabled && !PermissionHelper.allCriticalGranted(this)) {
                LinearLayout warnCard = MonokaiWidgets.createCard(this, theme);
                warnCard.setBackground(MonokaiTheme.roundRect(
                        this, MonokaiTheme.withAlpha(theme.orange, 20), MonokaiTheme.withAlpha(theme.orange, 140), 1.1f, 16f));
                warnCard.addView(MonokaiWidgets.createText(
                        this, "Atenção às permissões dos alertas", 14f, theme.orange, true));
                warnCard.addView(MonokaiWidgets.createSpacer(this, 4f));
                warnCard.addView(MonokaiWidgets.createText(
                        this,
                        "Otimização de bateria, notificações ou alarme exato precisam estar liberados para os lembretes funcionarem corretamente.",
                        12f, theme.textPrimary, false));
                warnCard.addView(MonokaiWidgets.createSpacer(this, 10f));
                warnCard.addView(MonokaiWidgets.createOutlineButton(
                        this, theme, "Verificar em Configurações", theme.orange,
                        v -> openSettings()));
                root.addView(warnCard);
                root.addView(MonokaiWidgets.createSpacer(this, 14f));
            }

            LinearLayout todayCard = MonokaiWidgets.createCard(this, theme);
            LocalDate today = LocalDate.now();
            String todayStr = today.format(CycleHelper.DATE_FMT);
            PillLogEntry todayEntry = cfg.findEntryForDate(todayStr);
            boolean isPauseToday = CycleHelper.isPauseDay(cfg, today);

            LinearLayout todayHeader = new LinearLayout(this);
            todayHeader.setOrientation(LinearLayout.HORIZONTAL);
            todayHeader.setGravity(Gravity.CENTER_VERTICAL);
            TextView todayTitle = MonokaiWidgets.createText(this, "Resumo de Hoje", 15f, theme.textPrimary, true);
            todayTitle.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            todayHeader.addView(todayTitle);

            if (isPauseToday) {
                todayHeader.addView(MonokaiWidgets.createBadge(this, "Pausa", theme.textSecondary));
            } else if (todayEntry != null && PillLogEntry.STATUS_TAKEN.equals(todayEntry.status)) {
                todayHeader.addView(MonokaiWidgets.createBadge(
                        this,
                        todayEntry.delayMinutes > 0 ? "Atrasado" : "Tomado",
                        todayEntry.delayMinutes > 0 ? theme.orange : theme.green
                ));
            } else {
                todayHeader.addView(MonokaiWidgets.createBadge(this, "Pendente", theme.yellow));
            }
            todayCard.addView(todayHeader);
            todayCard.addView(MonokaiWidgets.createSpacer(this, 10f));

            if (isPauseToday) {
                AlarmScheduler.dismissReminderNotification(this);
                todayCard.addView(MonokaiWidgets.createText(
                        this, "Semana de pausa — nenhum comprimido hoje.", 14f, theme.textPrimary, true));
                todayCard.addView(MonokaiWidgets.createSpacer(this, 6f));
                LocalDateTime nextAfterPause = CycleHelper.getNextAlarmDateTime(cfg, LocalDateTime.now());
                String pauseSub = (cfg.alertsEnabled && nextAfterPause != null)
                        ? "Alarme e notificações pausados até "
                                + nextAfterPause.toLocalDate().format(CycleHelper.BR_DATE_FMT)
                                + " às " + nextAfterPause.toLocalTime().format(CycleHelper.TIME_FMT)
                        : "Alarme e notificações pausados durante os 7 dias de pausa.";
                todayCard.addView(MonokaiWidgets.createText(
                        this, pauseSub, 12f, theme.cyan, false));
            } else if (todayEntry != null && PillLogEntry.STATUS_TAKEN.equals(todayEntry.status)) {
                todayCard.setBackground(MonokaiTheme.rippleRoundRect(
                        this, theme.dark, theme.surface, MonokaiTheme.withAlpha(theme.green, 110), 1.1f, 18f));
                todayCard.setClickable(true);
                todayCard.setFocusable(true);
                MonokaiWidgets.applyPressAnimation(todayCard);
                todayCard.setOnClickListener(v ->
                        MonokaiWidgets.showEditEntryModal(this, theme, cfg, todayEntry, this::buildUi));

                todayCard.addView(MonokaiWidgets.createText(
                        this, todayEntry.takenTime, 38f, theme.green, true));
                todayCard.addView(MonokaiWidgets.createText(
                        this, "Dose de hoje registrada (habitual: " + todayEntry.expectedTime + ")",
                        13f, theme.textSecondary, false));

                if (todayEntry.delayMinutes > 0) {
                    todayCard.addView(MonokaiWidgets.createSpacer(this, 4f));
                    todayCard.addView(MonokaiWidgets.createText(
                            this, CycleHelper.formatDelay(todayEntry.delayMinutes),
                            13f, theme.orange, true));
                } else {
                    int earlyMin = CycleHelper.computeEarlyMinutes(todayEntry.expectedTime, todayEntry.takenTime);
                    if (earlyMin > 0) {
                        todayCard.addView(MonokaiWidgets.createSpacer(this, 4f));
                        todayCard.addView(MonokaiWidgets.createText(
                                this, "Registrado " + CycleHelper.formatEarly(earlyMin) + " do habitual",
                                12f, theme.cyan, false));
                    }
                }

                LinearLayout editHint = new LinearLayout(this);
                editHint.setOrientation(LinearLayout.HORIZONTAL);
                editHint.setGravity(Gravity.CENTER_VERTICAL);
                LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                elp.topMargin = MonokaiTheme.dp(this, 10f);
                MonokaiIconView editIcon = new MonokaiIconView(this, MonokaiIconView.Icon.EDIT, theme.textSecondary);
                int es = MonokaiTheme.dp(this, 14f);
                editHint.addView(editIcon, new LinearLayout.LayoutParams(es, es));
                TextView editTv = MonokaiWidgets.createText(
                        this, "Toque neste registro para editar o horário", 12f, theme.textSecondary, true);
                LinearLayout.LayoutParams etlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                etlp.leftMargin = MonokaiTheme.dp(this, 6f);
                editHint.addView(editTv, etlp);
                todayCard.addView(editHint, elp);
            } else {
                String expectedTime = CycleHelper.getScheduledAlarmTimeForDate(cfg, today);
                todayCard.addView(MonokaiWidgets.createText(this, expectedTime, 38f, theme.textPrimary, true));

                if (!cfg.alertsEnabled) {
                    todayCard.addView(MonokaiWidgets.createText(
                            this, "Alertas desativados nas configurações", 13f, theme.textSecondary, false));
                } else {
                    LocalDateTime next = CycleHelper.getNextAlarmDateTime(cfg, LocalDateTime.now());
                    String nextLabel = next != null
                            ? next.toLocalDate().format(CycleHelper.BR_DATE_FMT) + " às " + next.toLocalTime().format(CycleHelper.TIME_FMT)
                            : "Não agendado";
                    todayCard.addView(MonokaiWidgets.createText(
                            this, "Próximo alarme: " + nextLabel, 13f, theme.textSecondary, false));

                    if (cfg.preReminderEnabled) {
                        LocalDateTime nextRem = CycleHelper.getNextReminderDateTime(cfg, LocalDateTime.now());
                        if (nextRem != null) {
                            todayCard.addView(MonokaiWidgets.createSpacer(this, 3f));
                            todayCard.addView(MonokaiWidgets.createText(
                                    this,
                                    "Lembrete prévio (3h antes): " + nextRem.toLocalDate().format(CycleHelper.BR_DATE_FMT)
                                            + " às " + nextRem.toLocalTime().format(CycleHelper.TIME_FMT),
                                    12f, theme.cyan, false));
                        }
                    }
                }

                todayCard.addView(MonokaiWidgets.createSpacer(this, 14f));
                todayCard.addView(MonokaiWidgets.createButton(
                        this, "Já tomei hoje", theme.green, theme.textOnAccent, v -> {
                            AlarmScheduler.markTakenToday(this);
                            cfg = CicloStorage.load(this);
                            MonokaiWidgets.showToast(this, theme, "Dose de hoje registrada!", theme.green);
                            buildUi();
                        }));
                todayCard.addView(MonokaiWidgets.createSpacer(this, 6f));
                TextView earlyHint = MonokaiWidgets.createText(
                        this, "Você pode marcar antes do horário habitual", 11f, theme.textSecondary, false);
                earlyHint.setGravity(Gravity.CENTER);
                todayCard.addView(earlyHint);
            }

            root.addView(todayCard);
            root.addView(MonokaiWidgets.createSpacer(this, 16f));

            YearMonth currentMonth = YearMonth.now();
            MonthlyStats stats = CycleHelper.computeMonthlyStats(cfg, currentMonth);
            LinearLayout summaryCard = MonokaiWidgets.createCard(this, theme);
            summaryCard.setBackground(MonokaiTheme.rippleRoundRect(
                    this, theme.dark, theme.surface, theme.border, 1f, 18f));
            summaryCard.setClickable(true);
            summaryCard.setFocusable(true);
            MonokaiWidgets.applyPressAnimation(summaryCard);
            summaryCard.setOnClickListener(v -> openHistory());

            LinearLayout sumHeader = new LinearLayout(this);
            sumHeader.setOrientation(LinearLayout.HORIZONTAL);
            sumHeader.setGravity(Gravity.CENTER_VERTICAL);
            TextView sumTitle = MonokaiWidgets.createText(
                    this, CycleHelper.formatMonthYear(currentMonth), 15f, theme.textPrimary, true);
            sumTitle.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            sumHeader.addView(sumTitle);
            int pct = stats.adherencePercent();
            if (pct >= 0) {
                sumHeader.addView(MonokaiWidgets.createBadge(
                        this, pct + "% aderência",
                        pct >= 90 ? theme.green : (pct >= 70 ? theme.orange : theme.pink)));
            }
            summaryCard.addView(sumHeader);
            summaryCard.addView(MonokaiWidgets.createSpacer(this, 12f));

            LinearLayout statRow = new LinearLayout(this);
            statRow.setOrientation(LinearLayout.HORIZONTAL);
            statRow.addView(buildMiniMetric("No horário", stats.onTime, theme.green),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            statRow.addView(MonokaiWidgets.createHorizontalSpacer(this, 8f));
            statRow.addView(buildMiniMetric("Atrasos", stats.delayed, theme.orange),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            statRow.addView(MonokaiWidgets.createHorizontalSpacer(this, 8f));
            statRow.addView(buildMiniMetric("Esquecidos", stats.forgotten, theme.pink),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            summaryCard.addView(statRow);

            summaryCard.addView(MonokaiWidgets.createSpacer(this, 12f));
            summaryCard.addView(new MonokaiWidgets.SegmentedBarView(
                    this, theme, stats.onTime, stats.delayed, stats.forgotten));

            root.addView(summaryCard);
            root.addView(MonokaiWidgets.createSpacer(this, 16f));

            LinearLayout recentHeader = new LinearLayout(this);
            recentHeader.setOrientation(LinearLayout.HORIZONTAL);
            recentHeader.setGravity(Gravity.CENTER_VERTICAL);
            TextView recTitle = MonokaiWidgets.createText(this, "Registros Recentes", 16f, theme.textPrimary, true);
            recTitle.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            recentHeader.addView(recTitle);

            TextView seeAllBtn = MonokaiWidgets.createText(this, "Ver histórico", 13f, theme.cyan, true);
            seeAllBtn.setPadding(MonokaiTheme.dp(this, 8f), MonokaiTheme.dp(this, 6f), 0, MonokaiTheme.dp(this, 6f));
            seeAllBtn.setClickable(true);
            MonokaiWidgets.applyPressAnimation(seeAllBtn);
            seeAllBtn.setOnClickListener(v -> openHistory());
            recentHeader.addView(seeAllBtn);
            root.addView(recentHeader);
            root.addView(MonokaiWidgets.createSpacer(this, 8f));

            if (cfg.history == null || cfg.history.isEmpty()) {
                LinearLayout emptyCard = MonokaiWidgets.createCard(this, theme);
                emptyCard.addView(MonokaiWidgets.createText(
                        this,
                        "Nenhum registro ainda. Quando você tomar o anticoncepcional, poderá consultar e editar seus horários aqui ou no histórico.",
                        13f, theme.textSecondary, false));
                root.addView(emptyCard);
            } else {
                String yesterdayStr = LocalDate.now().minusDays(1).format(CycleHelper.DATE_FMT);
                int count = Math.min(3, cfg.history.size());
                for (int i = 0; i < count; i++) {
                    PillLogEntry e = cfg.history.get(i);
                    LinearLayout item = MonokaiWidgets.createHistoryEntryCard(
                            this, theme, cfg, e, todayStr, yesterdayStr, this::buildUi);
                    LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    ilp.bottomMargin = MonokaiTheme.dp(this, 10f);
                    root.addView(item, ilp);
                }
            }

            scroll.addView(root);
            setContentView(scroll);
            MonokaiTheme.setupWindow(this, scroll, cfg.darkTheme);
            MonokaiWidgets.animateEnter(root, 0L);
        }

        private LinearLayout buildMiniMetric(String label, int value, int accent) {
            LinearLayout box = new LinearLayout(this);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setGravity(Gravity.CENTER);
            box.setBackground(MonokaiTheme.roundRect(
                    this,
                    MonokaiTheme.withAlpha(accent, 22),
                    MonokaiTheme.withAlpha(accent, 75),
                    1f,
                    14f
            ));
            int px = MonokaiTheme.dp(this, 8f);
            int py = MonokaiTheme.dp(this, 10f);
            box.setPadding(px, py, px, py);
            box.addView(MonokaiWidgets.createText(this, String.valueOf(value), 20f, accent, true));
            box.addView(MonokaiWidgets.createText(this, label, 11f, theme.textSecondary, true));
            return box;
        }
    }

    public static class HistoryActivity extends Activity {
        private CicloConfig cfg;
        private MonokaiTheme theme;
        private YearMonth selectedMonth;
        private LinearLayout dynamicContainer;
        private TextView monthLabelTv;

        @Override
        protected void onCreate(Bundle savedInstanceState) {
            super.onCreate(savedInstanceState);
            selectedMonth = YearMonth.now();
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

            LinearLayout topBar = new LinearLayout(this);
            topBar.setOrientation(LinearLayout.HORIZONTAL);
            topBar.setGravity(Gravity.CENTER_VERTICAL);

            int btnBox = MonokaiTheme.dp(this, 42f);
            MonokaiIconView backBtn = MonokaiWidgets.createTopBarIconButton(
                    this, theme, MonokaiIconView.Icon.BACK, theme.textPrimary, "Voltar",
                    v -> {
                        finish();
                        MonokaiTheme.applyCloseTransition(this);
                    });
            topBar.addView(backBtn, new LinearLayout.LayoutParams(btnBox, btnBox));

            LinearLayout titleCol = new LinearLayout(this);
            titleCol.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            tlp.leftMargin = MonokaiTheme.dp(this, 12f);
            titleCol.addView(MonokaiWidgets.createText(this, "Histórico", 20f, theme.textPrimary, true));
            titleCol.addView(MonokaiWidgets.createText(this, "Aderência ao tratamento", 12f, theme.textSecondary, false));
            topBar.addView(titleCol, tlp);

            root.addView(topBar);
            root.addView(MonokaiWidgets.createSpacer(this, 16f));

            LinearLayout monthNav = new LinearLayout(this);
            monthNav.setOrientation(LinearLayout.HORIZONTAL);
            monthNav.setGravity(Gravity.CENTER_VERTICAL);
            monthNav.setBackground(MonokaiTheme.roundRect(this, theme.surface, theme.border, 1f, 16f));
            int mp = MonokaiTheme.dp(this, 8f);
            monthNav.setPadding(mp, mp, mp, mp);

            TextView prevBtn = MonokaiWidgets.createOutlineButton(this, theme, " < ", theme.textPrimary, v -> {
                selectedMonth = selectedMonth.minusMonths(1);
                renderMonthContent(true);
            });
            monthLabelTv = MonokaiWidgets.createText(
                    this, CycleHelper.formatMonthYear(selectedMonth), 15f, theme.textPrimary, true);
            monthLabelTv.setGravity(Gravity.CENTER);
            monthLabelTv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView nextBtn = MonokaiWidgets.createOutlineButton(this, theme, " > ", theme.textPrimary, v -> {
                selectedMonth = selectedMonth.plusMonths(1);
                renderMonthContent(true);
            });

            monthNav.addView(prevBtn);
            monthNav.addView(monthLabelTv);
            monthNav.addView(nextBtn);
            root.addView(monthNav);
            root.addView(MonokaiWidgets.createSpacer(this, 14f));

            dynamicContainer = new LinearLayout(this);
            dynamicContainer.setOrientation(LinearLayout.VERTICAL);
            root.addView(dynamicContainer);

            scroll.addView(root);
            setContentView(scroll);
            MonokaiTheme.setupWindow(this, scroll, cfg.darkTheme);

            renderMonthContent(false);
        }

        private void renderMonthContent(boolean animate) {
            monthLabelTv.setText(CycleHelper.formatMonthYear(selectedMonth));
            dynamicContainer.removeAllViews();

            MonthlyStats stats = CycleHelper.computeMonthlyStats(cfg, selectedMonth);
            List<PillLogEntry> entries = CycleHelper.getEntriesForMonth(cfg, selectedMonth);

            LinearLayout summaryCard = MonokaiWidgets.createCard(this, theme);
            LinearLayout headerRow = new LinearLayout(this);
            headerRow.setOrientation(LinearLayout.HORIZONTAL);
            headerRow.setGravity(Gravity.CENTER_VERTICAL);

            TextView sumTitle = MonokaiWidgets.createText(
                    this, "Resumo Mensal", 16f, theme.textPrimary, true);
            sumTitle.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            headerRow.addView(sumTitle);

            int pct = stats.adherencePercent();
            if (pct >= 0) {
                headerRow.addView(MonokaiWidgets.createBadge(
                        this, pct + "% aderência",
                        pct >= 90 ? theme.green : (pct >= 70 ? theme.orange : theme.pink)));
            } else {
                headerRow.addView(MonokaiWidgets.createBadge(this, "Sem dados", theme.textSecondary));
            }
            summaryCard.addView(headerRow);
            summaryCard.addView(MonokaiWidgets.createSpacer(this, 14f));

            LinearLayout metricsRow = new LinearLayout(this);
            metricsRow.setOrientation(LinearLayout.HORIZONTAL);
            metricsRow.addView(buildMetricTile("Corretos", "no horário", stats.onTime, theme.green),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            metricsRow.addView(MonokaiWidgets.createHorizontalSpacer(this, 8f));
            metricsRow.addView(buildMetricTile("Atrasos", "registrados", stats.delayed, theme.orange),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            metricsRow.addView(MonokaiWidgets.createHorizontalSpacer(this, 8f));
            metricsRow.addView(buildMetricTile("Esquecidos", "no mês", stats.forgotten, theme.pink),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            summaryCard.addView(metricsRow);

            summaryCard.addView(MonokaiWidgets.createSpacer(this, 14f));
            summaryCard.addView(new MonokaiWidgets.SegmentedBarView(
                    this, theme, stats.onTime, stats.delayed, stats.forgotten));

            if (stats.totalActive() > 0 || stats.pause > 0) {
                summaryCard.addView(MonokaiWidgets.createSpacer(this, 10f));
                String detail = stats.totalTaken() + " de " + stats.totalActive() + " doses ativas tomadas";
                if (stats.pause > 0) {
                    detail += " • " + stats.pause + (stats.pause == 1 ? " dia de pausa" : " dias de pausa");
                }
                summaryCard.addView(MonokaiWidgets.createText(this, detail, 12f, theme.textSecondary, false));
            }

            dynamicContainer.addView(summaryCard);
            dynamicContainer.addView(MonokaiWidgets.createSpacer(this, 16f));

            LinearLayout listHeader = new LinearLayout(this);
            listHeader.setOrientation(LinearLayout.HORIZONTAL);
            listHeader.setGravity(Gravity.CENTER_VERTICAL);
            TextView listTitle = MonokaiWidgets.createText(this, "Registros do Mês", 16f, theme.textPrimary, true);
            listTitle.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            listHeader.addView(listTitle);
            listHeader.addView(MonokaiWidgets.createBadge(
                    this, entries.size() + (entries.size() == 1 ? " dia" : " dias"), theme.textSecondary));
            dynamicContainer.addView(listHeader);
            dynamicContainer.addView(MonokaiWidgets.createSpacer(this, 4f));
            dynamicContainer.addView(MonokaiWidgets.createText(
                    this, "Toque em qualquer registro para editar o horário.", 12f, theme.textSecondary, false));
            dynamicContainer.addView(MonokaiWidgets.createSpacer(this, 10f));

            if (entries.isEmpty()) {
                LinearLayout emptyCard = MonokaiWidgets.createCard(this, theme);
                emptyCard.addView(MonokaiWidgets.createText(
                        this,
                        "Nenhum registro encontrado em " + CycleHelper.formatMonthYear(selectedMonth) + ".",
                        13f, theme.textSecondary, false));
                dynamicContainer.addView(emptyCard);
            } else {
                String todayStr = LocalDate.now().format(CycleHelper.DATE_FMT);
                String yesterdayStr = LocalDate.now().minusDays(1).format(CycleHelper.DATE_FMT);
                for (PillLogEntry e : entries) {
                    LinearLayout item = MonokaiWidgets.createHistoryEntryCard(
                            this, theme, cfg, e, todayStr, yesterdayStr, () -> renderMonthContent(false));
                    LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    ilp.bottomMargin = MonokaiTheme.dp(this, 10f);
                    dynamicContainer.addView(item, ilp);
                }
            }

            if (animate) {
                MonokaiWidgets.animateEnter(dynamicContainer, 0L);
            }
        }

        private LinearLayout buildMetricTile(String title, String sub, int value, int accent) {
            LinearLayout box = new LinearLayout(this);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setGravity(Gravity.CENTER);
            box.setBackground(MonokaiTheme.roundRect(
                    this,
                    MonokaiTheme.withAlpha(accent, 22),
                    MonokaiTheme.withAlpha(accent, 85),
                    1f,
                    14f
            ));
            int px = MonokaiTheme.dp(this, 8f);
            int py = MonokaiTheme.dp(this, 12f);
            box.setPadding(px, py, px, py);
            box.addView(MonokaiWidgets.createText(this, String.valueOf(value), 24f, accent, true));
            box.addView(MonokaiWidgets.createText(this, title, 12f, theme.textPrimary, true));
            box.addView(MonokaiWidgets.createText(this, sub, 10f, theme.textSecondary, false));
            return box;
        }
    }

    public static class SettingsActivity extends Activity {
        private static final int REQ_EXPORT_JSON = 3101;
        private static final int REQ_IMPORT_JSON = 3102;

        private CicloConfig cfg;
        private MonokaiTheme theme;
        private String pendingImportJson;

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
            if (pendingImportJson != null) {
                final String raw = pendingImportJson;
                pendingImportJson = null;
                showImportModeModal(raw);
            }
        }

        private void buildUi() {
            ScrollView scroll = new ScrollView(this);
            scroll.setFillViewport(true);

            LinearLayout root = new LinearLayout(this);
            root.setOrientation(LinearLayout.VERTICAL);
            int p = MonokaiTheme.dp(this, 18f);
            root.setPadding(p, p, p, p);

            LinearLayout topBar = new LinearLayout(this);
            topBar.setOrientation(LinearLayout.HORIZONTAL);
            topBar.setGravity(Gravity.CENTER_VERTICAL);

            int btnBox = MonokaiTheme.dp(this, 42f);
            MonokaiIconView backBtn = MonokaiWidgets.createTopBarIconButton(
                    this, theme, MonokaiIconView.Icon.BACK, theme.textPrimary, "Voltar",
                    v -> {
                        finish();
                        MonokaiTheme.applyCloseTransition(this);
                    });
            topBar.addView(backBtn, new LinearLayout.LayoutParams(btnBox, btnBox));

            TextView title = MonokaiWidgets.createText(this, "Configurações", 20f, theme.textPrimary, true);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            tlp.leftMargin = MonokaiTheme.dp(this, 12f);
            topBar.addView(title, tlp);

            root.addView(topBar);
            root.addView(MonokaiWidgets.createSpacer(this, 16f));

            LinearLayout alertsCard = MonokaiWidgets.createCard(this, theme);
            alertsCard.addView(MonokaiWidgets.createText(this, "Horário da Pílula e Alertas", 16f, theme.textPrimary, true));
            alertsCard.addView(MonokaiWidgets.createSpacer(this, 12f));

            LinearLayout timeRow = new LinearLayout(this);
            timeRow.setOrientation(LinearLayout.HORIZONTAL);
            timeRow.setGravity(Gravity.CENTER_VERTICAL);
            timeRow.setBackground(MonokaiTheme.rippleRoundRect(
                    this, theme.dark, theme.surfaceElevated, theme.border, 1f, 14f));
            int tp = MonokaiTheme.dp(this, 14f);
            timeRow.setPadding(tp, tp, tp, tp);
            timeRow.setClickable(true);
            MonokaiWidgets.applyPressAnimation(timeRow);
            timeRow.setOnClickListener(v -> MonokaiWidgets.showTimePickerModal(
                    this, theme, "Horário habitual da pílula", cfg.usualTime, hhmm -> {
                        cfg.usualTime = hhmm;
                        saveAndReschedule("Horário atualizado para " + hhmm);
                        buildUi();
                    }));

            LinearLayout timeCol = new LinearLayout(this);
            timeCol.setOrientation(LinearLayout.VERTICAL);
            timeCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            timeCol.addView(MonokaiWidgets.createText(this, "Horário habitual", 12f, theme.textSecondary, true));
            timeCol.addView(MonokaiWidgets.createText(this, cfg.usualTime, 28f, theme.pink, true));
            String preHint = cfg.alertsEnabled && cfg.preReminderEnabled
                    ? "Lembrete prévio às " + CycleHelper.getPreReminderTimeLabel(cfg.usualTime) + " (3h antes)"
                    : "Lembrete prévio desativado";
            timeCol.addView(MonokaiWidgets.createText(this, preHint, 12f, theme.cyan, false));
            timeRow.addView(timeCol);

            timeRow.addView(MonokaiWidgets.createBadge(this, "Alterar", theme.pink));
            alertsCard.addView(timeRow);
            alertsCard.addView(MonokaiWidgets.createSpacer(this, 14f));

            LinearLayout allAlertsRow = new LinearLayout(this);
            allAlertsRow.setOrientation(LinearLayout.HORIZONTAL);
            allAlertsRow.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout allAlertsText = new LinearLayout(this);
            allAlertsText.setOrientation(LinearLayout.VERTICAL);
            allAlertsText.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            allAlertsText.addView(MonokaiWidgets.createText(this, "Alertas diários", 15f, theme.textPrimary, true));
            allAlertsText.addView(MonokaiWidgets.createText(
                    this, "Ativa ou desativa o alarme e as notificações", 12f, theme.textSecondary, false));
            allAlertsRow.addView(allAlertsText);

            MonokaiWidgets.MonokaiSwitch alertsSwitch = new MonokaiWidgets.MonokaiSwitch(this, theme, cfg.alertsEnabled);
            alertsSwitch.setOnCheckedChangeListener(checked -> {
                cfg.alertsEnabled = checked;
                saveAndReschedule(checked ? "Alertas ativados" : "Alertas desativados");
                buildUi();
            });
            allAlertsRow.addView(alertsSwitch);
            alertsCard.addView(allAlertsRow);
            alertsCard.addView(MonokaiWidgets.createSpacer(this, 12f));

            LinearLayout preRemRow = new LinearLayout(this);
            preRemRow.setOrientation(LinearLayout.HORIZONTAL);
            preRemRow.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout preRemText = new LinearLayout(this);
            preRemText.setOrientation(LinearLayout.VERTICAL);
            preRemText.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            preRemText.addView(MonokaiWidgets.createText(this, "Notificação 3h antes", 15f, theme.textPrimary, true));
            preRemText.addView(MonokaiWidgets.createText(
                    this, "Envia aviso diário cerca de 3 horas antes da pílula", 12f, theme.textSecondary, false));
            preRemRow.addView(preRemText);

            MonokaiWidgets.MonokaiSwitch preRemSwitch = new MonokaiWidgets.MonokaiSwitch(this, theme, cfg.preReminderEnabled);
            preRemSwitch.setSwitchEnabled(cfg.alertsEnabled);
            preRemSwitch.setOnCheckedChangeListener(checked -> {
                cfg.preReminderEnabled = checked;
                saveAndReschedule(checked ? "Lembrete de 3h ativado" : "Lembrete de 3h desativado");
                buildUi();
            });
            preRemRow.addView(preRemSwitch);
            alertsCard.addView(preRemRow);

            root.addView(alertsCard);
            root.addView(MonokaiWidgets.createSpacer(this, 14f));

            LinearLayout cycleCard = MonokaiWidgets.createCard(this, theme);
            cycleCard.addView(MonokaiWidgets.createText(this, "Ciclo 21", 16f, theme.textPrimary, true));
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
                        CycleHelper.syncPauseDaysInHistory(cfg);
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

            String todayStr = LocalDate.now().format(CycleHelper.DATE_FMT);
            PillLogEntry todayEntry = cfg.findEntryForDate(todayStr);
            String todayBtnLabel = (todayEntry != null && PillLogEntry.STATUS_TAKEN.equals(todayEntry.status))
                    ? "Hoje: Já tomado às " + todayEntry.takenTime + " (alterar)"
                    : "Hoje: Definir horário planejado / marcar tomado";
            cycleCard.addView(MonokaiWidgets.createOutlineButton(
                    this, theme, todayBtnLabel, theme.textPrimary, v -> openTodayStatusModal()));

            root.addView(cycleCard);
            root.addView(MonokaiWidgets.createSpacer(this, 14f));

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

            LinearLayout permCard = MonokaiWidgets.createCard(this, theme);
            permCard.addView(MonokaiWidgets.createText(this, "Bateria, Permissões e Testes", 16f, theme.textPrimary, true));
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
            permCard.addView(MonokaiWidgets.createSpacer(this, 8f));
            permCard.addView(MonokaiWidgets.createOutlineButton(
                    this, theme, "Testar notificação (3h antes)", theme.cyan,
                    v -> {
                        if (!PermissionHelper.hasNotificationPermission(this)) {
                            PermissionHelper.requestNotificationPermission(this);
                        } else {
                            AlarmScheduler.showPreReminderNotification(this, cfg.usualTime, true);
                            MonokaiWidgets.showToast(this, theme, "Notificação de teste enviada!", theme.cyan);
                        }
                    }));

            root.addView(permCard);
            root.addView(MonokaiWidgets.createSpacer(this, 14f));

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
                LocalDate newPauseStart = cal.getPauseWeekStart();
                if (newPauseStart != null) {
                    cfg.pauseWeekStartDate = newPauseStart.format(CycleHelper.DATE_FMT);
                    LocalDate estimatedStart = CycleHelper.estimateStartDateFromPauseWeek(
                            newPauseStart, LocalDate.now());
                    String estBr = estimatedStart.format(CycleHelper.BR_DATE_FMT);
                    MonokaiWidgets.showModalList(
                            this,
                            theme,
                            "Início previsto: " + estBr + ". Está correto?",
                            Arrays.asList(
                                    "Sim, usar " + estBr + " como início",
                                    "Não, editar manualmente no calendário"
                            ),
                            idx -> {
                                if (idx == 0) {
                                    cfg.startDate = estimatedStart.format(CycleHelper.DATE_FMT);
                                    CycleHelper.syncPauseDaysInHistory(cfg);
                                    saveAndReschedule("Pausa e início atualizados");
                                    buildUi();
                                } else {
                                    CycleHelper.syncPauseDaysInHistory(cfg);
                                    saveAndReschedule("Semana de pausa atualizada");
                                    buildUi();
                                    openStartDateModal(estimatedStart);
                                }
                            }
                    );
                }
            });
        }

        private void openStartDateModal() {
            openStartDateModal(CycleHelper.parseDate(cfg.startDate));
        }

        private void openStartDateModal(LocalDate initialDate) {
            MonokaiCalendarView cal = new MonokaiCalendarView(this, theme, MonokaiCalendarView.Mode.SINGLE_DATE);
            if (initialDate != null) cal.setSelectedDate(initialDate);
            showCalendarModal("Dia de início do ciclo", cal, () -> {
                cfg.startDate = cal.getSelectedDate().format(CycleHelper.DATE_FMT);
                CycleHelper.syncPauseDaysInHistory(cfg);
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
                LocalDate d = CycleHelper.parseDate(e.date);
                if (PillLogEntry.STATUS_FORGOTTEN.equals(e.status)
                        && (d == null || !CycleHelper.isPauseDay(cfg, d))) {
                    currentForgotten.add(e.date);
                }
            }
            MonokaiCalendarView cal = new MonokaiCalendarView(this, theme, MonokaiCalendarView.Mode.FORGOTTEN_DAYS);
            cal.setForgottenRange(start, currentForgotten, cfg);
            showCalendarModal("Marcar dias esquecidos", cal, () -> {
                CycleHelper.populatePastHistoryFromSetup(cfg, start, cal.getForgottenDates());
                saveAndReschedule("Dias esquecidos atualizados");
                buildUi();
            });
        }

        private void openTodayStatusModal() {
            if (CycleHelper.isPauseDay(cfg, LocalDate.now())) {
                MonokaiWidgets.showToast(this, theme, "Hoje é dia de pausa — nenhuma pílula prevista.", theme.cyan);
                return;
            }
            String todayStr = LocalDate.now().format(CycleHelper.DATE_FMT);
            MonokaiWidgets.showModalList(
                    this,
                    theme,
                    "Status de hoje",
                    Arrays.asList(
                            "Marcar como já tomado agora",
                            "Editar horário em que tomei hoje",
                            "Definir horário planejado para hoje (pendente)"
                    ),
                    idx -> {
                        if (idx == 0) {
                            AlarmScheduler.markTakenToday(this);
                            cfg = CicloStorage.load(this);
                            MonokaiWidgets.showToast(this, theme, "Hoje marcado como tomado!", theme.green);
                            buildUi();
                        } else if (idx == 1) {
                            PillLogEntry existing = cfg.findEntryForDate(todayStr);
                            String initial = (existing != null && existing.takenTime != null && !existing.takenTime.isEmpty())
                                    ? existing.takenTime
                                    : LocalTime.now().format(CycleHelper.TIME_FMT);
                            MonokaiWidgets.showTimePickerModal(this, theme, "Que horas você tomou hoje?", initial, hhmm -> {
                                String expected = CycleHelper.getExpectedTimeForDate(cfg, LocalDate.now());
                                int delay = CycleHelper.computeDelayMinutes(expected, hhmm);
                                cfg.upsertEntry(new PillLogEntry(
                                        todayStr, PillLogEntry.STATUS_TAKEN, expected, hhmm, delay));
                                cfg.snoozeCount = 0;
                                cfg.snoozeUntilMillis = 0L;
                                if (todayStr.equals(cfg.todayOverrideDate)) {
                                    cfg.todayOverrideDate = "";
                                    cfg.todayOverrideTime = "";
                                }
                                saveAndReschedule("Horário de hoje salvo: " + hhmm);
                                buildUi();
                            });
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
            backdrop.setBackgroundColor(MonokaiTheme.withAlpha(0xFF000000, 185));
            backdrop.setClickable(true);

            LinearLayout card = MonokaiWidgets.createCard(this, theme);
            card.setBackground(MonokaiTheme.roundRect(this, theme.surfaceElevated, theme.border, 1f, 22f));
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
                    this, theme, "Cancelar", theme.textSecondary,
                    v -> MonokaiWidgets.dismissModal(contentRoot, backdrop, card, null)), alp);
            actions.addView(MonokaiWidgets.createButton(
                    this, "Salvar", theme.green, theme.textOnAccent,
                    v -> MonokaiWidgets.dismissModal(contentRoot, backdrop, card, onConfirm)), alp);
            card.addView(actions);

            backdrop.setOnClickListener(v -> MonokaiWidgets.dismissModal(contentRoot, backdrop, card, null));
            backdrop.addView(card, clp);
            MonokaiWidgets.showModalBackdrop(contentRoot, backdrop, card);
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
                    pendingImportJson = bos.toString(StandardCharsets.UTF_8.name());
                } catch (Exception e) {
                    MonokaiWidgets.showToast(this, theme, "Erro ao ler arquivo JSON", theme.pink);
                }
            }
        }

        private void showImportModeModal(String raw) {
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
        }
    }
}
