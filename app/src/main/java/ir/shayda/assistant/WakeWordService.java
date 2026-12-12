package ir.shayda.assistant;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.media.AudioManager;
import android.provider.Settings;
import android.content.ActivityNotFoundException;
import android.content.pm.PackageManager;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.speech.tts.TextToSpeech;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;

import org.json.JSONObject;
import org.vosk.Model;
import org.vosk.Recognizer;
import org.vosk.android.RecognitionListener;
import org.vosk.android.SpeechService;

import java.io.File;
import java.text.DateFormat;
import java.util.Date;
import java.util.Locale;

/** User-started, visible-notification microphone service for local wake-word detection. */
public class WakeWordService extends Service implements RecognitionListener {
    public static final String ACTION_START = "ir.shayda.assistant.action.START_WAKE";
    public static final String ACTION_STOP = "ir.shayda.assistant.action.STOP_WAKE";
    public static final String ACTION_STATUS = "ir.shayda.assistant.action.WAKE_STATUS";
    public static final String EXTRA_STATUS = "status";
    private static final String CHANNEL = "shayda_microphone";
    private static final int NOTIFICATION_ID = 703;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Model model;
    private Recognizer recognizer;
    private SpeechService speech;
    private TextToSpeech tts;
    private boolean ttsReady;
    private boolean commandMode;
    private boolean stopping;
    private long lastWakeAt;

    @Override public void onCreate() {
        super.onCreate();
        createChannel();
        tts = new TextToSpeech(this, result -> {
            if (result == TextToSpeech.SUCCESS) {
                int language = tts.setLanguage(new Locale("fa", "IR"));
                ttsReady = language != TextToSpeech.LANG_MISSING_DATA && language != TextToSpeech.LANG_NOT_SUPPORTED;
            }
        });
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) { stopSelf(); return START_NOT_STICKY; }
        try {
            startForeground(NOTIFICATION_ID, buildNotification("شیدا آمادهٔ شنیدن عبارت بیدارباش است"));
            File modelDir = new File(getFilesDir(), "vosk-model-fa");
            if (!new File(modelDir, "conf").exists() && !new File(modelDir, "am").exists()) {
                broadcastStatus("ابتدا در برنامه یک مدل معتبر Vosk انتخاب کن."); stopSelf(); return START_NOT_STICKY;
            }
            if (model == null) model = new Model(modelDir.getAbsolutePath());
            stopping = false;
            startRecognizer();
            broadcastStatus("بیدارباش فعال است؛ بگو «شیدا».");
        } catch (Exception e) {
            broadcastStatus("شروع بیدارباش ناموفق بود: " + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
            stopSelf();
        }
        return START_STICKY;
    }

    private void startRecognizer() throws Exception {
        stopRecognizer();
        recognizer = new Recognizer(model, 16000.0f);
        speech = new SpeechService(recognizer, 16000.0f);
        speech.startListening(this);
    }

    private void stopRecognizer() {
        if (speech != null) { try { speech.stop(); } catch (Exception ignored) {} try { speech.shutdown(); } catch (Exception ignored) {} speech = null; }
        if (recognizer != null) { try { recognizer.close(); } catch (Exception ignored) {} recognizer = null; }
    }

    @Override public void onResult(String json) { handleResult(json); }
    @Override public void onFinalResult(String json) { handleResult(json); }
    @Override public void onPartialResult(String json) {
        try {
            String text = new JSONObject(json).optString("partial", "");
            if (!commandMode && containsWakeWord(text)) wakeUp();
        } catch (Exception ignored) {}
    }
    @Override public void onError(Exception e) {
        if (!stopping) { broadcastStatus("شنود متوقف شد: " + (e.getMessage() == null ? "خطای میکروفون" : e.getMessage())); handler.postDelayed(this::restartSafely, 1200); }
    }
    @Override public void onTimeout() { if (!stopping) handler.postDelayed(this::restartSafely, 250); }

    private void handleResult(String json) {
        try {
            String text = new JSONObject(json).optString("text", "").trim();
            if (text.isEmpty()) return;
            if (!commandMode && containsWakeWord(text)) wakeUp();
            else if (commandMode) {
                commandMode = false;
                String reply = executeVoiceCommand(text);
                broadcastStatus("فرمان شنیده شد: " + text + "\n" + reply);
                speak(reply);
                if (reply.startsWith("بیدارباش متوقف می‌شود")) handler.postDelayed(this::stopSelf, 1200);
                else handler.postDelayed(this::restartSafely, 1800);
            }
        } catch (Exception ignored) {}
    }

    private boolean containsWakeWord(String s) {
        String n = s.replace('ي','ی').replace('ك','ک').replaceAll("[،.!؟?]", " ").trim();
        return n.matches(".*(^|\\s)شیدا($|\\s).*") || n.equals("شیدا") || n.contains("شیدا");
    }

    private void wakeUp() {
        if (commandMode || System.currentTimeMillis() - lastWakeAt < 2500) return;
        lastWakeAt = System.currentTimeMillis(); commandMode = true;
        broadcastStatus("بله هادی؟ بگو چه کاری انجام بدهم.");
        updateNotification("عبارت بیدارباش شنیده شد؛ منتظر فرمان صوتی");
        speak("بله، بگو هادی جان");
        handler.postDelayed(this::restartSafely, 1600);
    }

    private String normalize(String input) {
        return input == null ? "" : input.replace('ي','ی').replace('ك','ک')
                .replace('‌',' ').replaceAll("[،.!؟?]", " ").replaceAll("\\s+", " ").trim().toLowerCase(Locale.ROOT);
    }

    /** Offline, explicit allow-list of everyday device actions; never executes user text as shell. */
    private String executeVoiceCommand(String input) {
        String s = normalize(input);
        String accessibilityReply = ShaydaAccessibilityService.executeVoiceCommand(s);
        if (accessibilityReply != null) return accessibilityReply;
        if (s.contains("سلام") || s.contains("درود")) return "سلام هادی جان! شیدا آماده است.";
        if (s.contains("ساعت") || s.contains("زمان")) return "الان ساعت " + DateFormat.getTimeInstance(DateFormat.SHORT, new Locale("fa","IR")).format(new Date()) + " است.";
        if (s.contains("تاریخ") || s.contains("امروز چندمه")) return "امروز " + DateFormat.getDateInstance(DateFormat.FULL, new Locale("fa","IR")).format(new Date()) + " است.";
        if (s.contains("خوبی") || s.contains("حالت چطوره")) return "ممنون هادی جان، آماده‌ام کمک کنم.";
        if (s.contains("اسم") || s.contains("کی هستی")) return "من شیدا هستم؛ دستیار صوتی آفلاین تو.";
        if (s.contains("متوقف شو") || s.contains("شنود را خاموش کن") || s.equals("بخواب")) return "بیدارباش متوقف می‌شود. برای فعال‌کردن دوباره، برنامه را باز کن.";

        if (s.contains("صدای گوشی را زیاد") || s.contains("صدا رو زیاد") || s.contains("ولوم بالا") || s.contains("صدای بیشتر")) {
            AudioManager a=(AudioManager)getSystemService(AUDIO_SERVICE); a.adjustStreamVolume(AudioManager.STREAM_MUSIC,AudioManager.ADJUST_RAISE,AudioManager.FLAG_SHOW_UI); return "صدای رسانه را زیاد کردم.";
        }
        if (s.contains("صدای گوشی را کم") || s.contains("صدا رو کم") || s.contains("ولوم پایین") || s.contains("صدای کمتر")) {
            AudioManager a=(AudioManager)getSystemService(AUDIO_SERVICE); a.adjustStreamVolume(AudioManager.STREAM_MUSIC,AudioManager.ADJUST_LOWER,AudioManager.FLAG_SHOW_UI); return "صدای رسانه را کم کردم.";
        }
        if (s.contains("بی صدا") || s.contains("سایلنت") || s.contains("قطع صدای رسانه")) {
            AudioManager a=(AudioManager)getSystemService(AUDIO_SERVICE); a.adjustStreamVolume(AudioManager.STREAM_MUSIC,AudioManager.ADJUST_MUTE,AudioManager.FLAG_SHOW_UI); return "صدای رسانه را قطع کردم.";
        }
        if (s.contains("تنظیمات وای فای") || s.contains("تنظیمات وایفای")) return openSettings(Settings.ACTION_WIFI_SETTINGS, "تنظیمات وای‌فای را باز کردم.");
        if (s.contains("وای فای را روشن") || s.contains("وای فای روشن") || s.contains("وای فای را خاموش") || s.contains("وای فای خاموش")) {
            String command = (s.contains("خاموش") ? "svc wifi disable" : "svc wifi enable");
            if (runFixedRootCommand(command)) return s.contains("خاموش") ? "وای‌فای را خاموش کردم." : "وای‌فای را روشن کردم.";
            return openSettings(Settings.ACTION_WIFI_SETTINGS, "دسترسی مستقیم در دسترس نبود؛ تنظیمات وای‌فای را باز کردم تا خودت تغییرش بدهی.");
        }
        if (s.contains("بلوتوث را روشن") || s.contains("بلوتوث روشن") || s.contains("بلوتوث را خاموش") || s.contains("بلوتوث خاموش")) {
            String command = (s.contains("خاموش") ? "cmd bluetooth_manager disable" : "cmd bluetooth_manager enable");
            if (runFixedRootCommand(command)) return s.contains("خاموش") ? "درخواست خاموش‌کردن بلوتوث اجرا شد." : "درخواست روشن‌کردن بلوتوث اجرا شد.";
            return openSettings(Settings.ACTION_BLUETOOTH_SETTINGS, "تنظیمات بلوتوث را باز کردم؛ تغییر مستقیم توسط اندروید محدود شده است.");
        }
        if (s.contains("تنظیمات دسترس پذیری") || s.contains("تنظیمات دسترسپذیری")) return openSettings(Settings.ACTION_ACCESSIBILITY_SETTINGS,"تنظیمات دسترس‌پذیری را باز کردم.");
        if (s.contains("تنظیمات صدا") || s.contains("تنظیمات صوت")) return openSettings(Settings.ACTION_SOUND_SETTINGS,"تنظیمات صدا را باز کردم.");
        if (s.contains("تنظیمات باتری") || s.contains("ذخیره باتری")) return openSettings(Settings.ACTION_BATTERY_SAVER_SETTINGS,"تنظیمات باتری را باز کردم.");
        if (s.contains("تنظیمات صفحه") || s.contains("روشنایی")) return openSettings(Settings.ACTION_DISPLAY_SETTINGS,"تنظیمات نمایشگر را باز کردم.");
        if (s.contains("تنظیمات برنامه") || s.contains("مدیریت برنامه")) return openSettings(Settings.ACTION_APPLICATION_SETTINGS,"تنظیمات برنامه‌ها را باز کردم.");
        if (s.contains("تنظیمات گوشی") || s.contains("تنظیمات را باز کن")) return openSettings(Settings.ACTION_SETTINGS,"تنظیمات گوشی را باز کردم.");
        if (s.contains("دوربین را باز") || s.equals("دوربین")) return launchApp("android.media.action.IMAGE_CAPTURE", "دوربین را باز کردم.");
        if (s.contains("شماره گیر") || s.contains("شماره‌گیر") || s.contains("تماس را باز")) return launchApp("android.intent.action.DIAL", "شماره‌گیر را باز کردم؛ تماس را خودت تأیید کن.");
        if (s.contains("ماشین حساب")) return launchLabeledApp("calculator", "ماشین‌حساب را باز کردم.");
        if (s.contains("ساعت") && (s.contains("برنامه") || s.contains("اپلیکیشن"))) return launchLabeledApp("clock", "برنامهٔ ساعت را باز کردم.");
        if ((s.startsWith("برنامه ") || s.startsWith("اپلیکیشن ")) && s.endsWith(" را باز کن")) {
            String appName = s.substring(s.indexOf(' ') + 1, s.length() - " را باز کن".length()).trim();
            String appReply = launchInstalledAppByName(appName);
            if (appReply != null) return appReply;
        }
        if (s.contains("خداحافظ") || s.contains("فعلا") || s.contains("فعلاً")) return "فعلاً هادی جان. هر وقت گفتی شیدا، آماده‌ام.";
        return "این فرمان را در فهرست فرمان‌های آفلاین ندارم. بگو: تنظیمات را باز کن، وای‌فای را روشن کن، بلوتوث را خاموش کن، صدای گوشی را زیاد کن، دوربین را باز کن یا ماشین‌حساب را باز کن.";
    }

    private String openSettings(String action, String success) {
        try { Intent i=new Intent(action); i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); startActivity(i); return success; }
        catch (Exception e) { return "بازکردن این صفحه در این نسخهٔ اندروید ممکن نشد."; }
    }
    private String launchApp(String action, String success) {
        try { Intent i=new Intent(action); i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); startActivity(i); return success; }
        catch (Exception e) { return "برنامهٔ موردنظر روی گوشی پیدا نشد."; }
    }
    private String launchInstalledAppByName(String term) {
        PackageManager pm = getPackageManager();
        for (android.content.pm.ApplicationInfo app : pm.getInstalledApplications(0)) {
            String label = String.valueOf(pm.getApplicationLabel(app)).toLowerCase(Locale.ROOT);
            if (!term.isEmpty() && label.contains(term.toLowerCase(Locale.ROOT))) {
                Intent i = pm.getLaunchIntentForPackage(app.packageName);
                if (i != null) { i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); startActivity(i); return "برنامهٔ " + term + " را باز کردم."; }
            }
        }
        return "برنامهٔ «" + term + "» را پیدا نکردم؛ نامش را دقیق‌تر بگو یا از فهرست برنامه‌ها بازش کن.";
    }

    private String launchLabeledApp(String term, String success) {
        PackageManager pm=getPackageManager();
        for (android.content.pm.ApplicationInfo app : pm.getInstalledApplications(0)) {
            String label=String.valueOf(pm.getApplicationLabel(app)).toLowerCase(Locale.ROOT);
            if (label.contains(term)) { Intent i=pm.getLaunchIntentForPackage(app.packageName); if(i!=null){i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);startActivity(i);return success;} }
        }
        return "برنامهٔ موردنظر پیدا نشد؛ می‌توانی آن را از صفحهٔ برنامه‌ها باز کنی.";
    }
    private boolean runFixedRootCommand(String command) {
        if (!command.equals("svc wifi enable") && !command.equals("svc wifi disable") && !command.equals("cmd bluetooth_manager enable") && !command.equals("cmd bluetooth_manager disable")) return false;
        try {
            Process p=Runtime.getRuntime().exec(new String[]{"su","-c",command});
            if (!p.waitFor(2, java.util.concurrent.TimeUnit.SECONDS)) { p.destroyForcibly(); return false; }
            return p.exitValue()==0;
        } catch(Exception e) { return false; }
    }

    private void speak(String text) {
        if (tts != null && ttsReady) tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "shayda-wake-reply");
    }
    private void restartSafely() {
        if (stopping || model == null) return;
        try { startRecognizer(); updateNotification(commandMode ? "منتظر فرمان صوتی" : "در حال شنیدن عبارت «شیدا»"); }
        catch (Exception e) { broadcastStatus("راه‌اندازی مجدد شنود ناموفق بود."); }
    }
    private void broadcastStatus(String message) {
        Intent i = new Intent(ACTION_STATUS); i.setPackage(getPackageName()); i.putExtra(EXTRA_STATUS, message); sendBroadcast(i);
        updateNotification(message.length() > 70 ? message.substring(0, 67) + "…" : message);
    }
    private void createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(CHANNEL, "شنود صوتی شیدا", NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("اعلان دائمی هنگام فعال بودن میکروفون برای بیدارباش شیدا");
            getSystemService(NotificationManager.class).createNotificationChannel(channel);
        }
    }
    private Notification buildNotification(String text) {
        Intent stop = new Intent(this, WakeWordService.class).setAction(ACTION_STOP);
        PendingIntent pending = PendingIntent.getService(this, 704, stop, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent content = PendingIntent.getActivity(this, 705, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new NotificationCompat.Builder(this, CHANNEL).setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle("شیدا فعال است").setContentText(text).setContentIntent(content)
                .setOngoing(true).setCategory(NotificationCompat.CATEGORY_SERVICE)
                .addAction(android.R.drawable.ic_media_pause, "توقف شنود", pending).build();
    }
    private void updateNotification(String text) {
        if (Build.VERSION.SDK_INT >= 26) getSystemService(NotificationManager.class).notify(NOTIFICATION_ID, buildNotification(text));
    }
    @Override public void onDestroy() {
        stopping = true; handler.removeCallbacksAndMessages(null); stopRecognizer();
        if (model != null) { try { model.close(); } catch (Exception ignored) {} model = null; }
        if (tts != null) { try { tts.stop(); tts.shutdown(); } catch (Exception ignored) {} tts = null; }
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE); else stopForeground(true);
        Intent statusIntent = new Intent(ACTION_STATUS); statusIntent.setPackage(getPackageName()); statusIntent.putExtra(EXTRA_STATUS, "بیدارباش شیدا متوقف شد."); sendBroadcast(statusIntent); super.onDestroy();
    }
    @Nullable @Override public IBinder onBind(Intent intent) { return null; }
}
