package ir.shayda.assistant;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.IntentFilter;
import android.content.ActivityNotFoundException;
import android.app.AlertDialog;
import android.provider.Settings;
import java.io.ByteArrayOutputStream;
import android.os.Build;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.documentfile.provider.DocumentFile;

import org.json.JSONArray;
import org.json.JSONObject;
import org.vosk.Model;
import org.vosk.Recognizer;
import org.vosk.android.RecognitionListener;
import org.vosk.android.SpeechService;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.text.DateFormat;
import java.util.Date;
import java.util.Locale;

/** SHAYDA: Persian offline speech prototype with local replies and persistent chat history. */
public class MainActivity extends Activity implements RecognitionListener {
    private static final int PICK_MODEL = 41;
    private static final int MIC_PERMISSION = 42;
    private static final int MAX_HISTORY = 80;
    private TextView status, transcript, conversation;
    private Button chooseModel, listenButton, clearButton, wakeButton, commandsButton, rootButton, accessibilityButton;
    private boolean wakeActive = false;
    private boolean pendingWakePermission = false;
    private final BroadcastReceiver wakeReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (intent != null && WakeWordService.ACTION_STATUS.equals(intent.getAction())) {
                String message = intent.getStringExtra(WakeWordService.EXTRA_STATUS);
                if (message != null && status != null) {
                    status.setText(message);
                    if (message.contains("متوقف شد")) {
                        wakeActive = false;
                        if (wakeButton != null) wakeButton.setText("۳. فعال‌سازی بیدارباش «شیدا» در پس‌زمینه");
                    }
                }
            }
        }
    };
    private Model model;
    private Recognizer recognizer;
    private SpeechService speech;
    private TextToSpeech tts;
    private boolean ttsReady = false;
    private boolean listening = false;
    private final android.os.Handler mainHandler = new android.os.Handler();
    private final StringBuilder chatText = new StringBuilder();
    private android.content.SharedPreferences prefs;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("shayda_local", MODE_PRIVATE);
        buildUi();
        restoreHistory();
        tts = new TextToSpeech(this, result -> {
            if (result == TextToSpeech.SUCCESS) {
                int lang = tts.setLanguage(new Locale("fa", "IR"));
                ttsReady = lang != TextToSpeech.LANG_MISSING_DATA && lang != TextToSpeech.LANG_NOT_SUPPORTED;
                if (!ttsReady) {
                    runOnUiThread(() -> status.setText("موتور صدای فارسی پیدا نشد؛ از تنظیمات تبدیل متن به گفتار اندروید، صدای فارسی را نصب یا انتخاب کن."));
                }
            }
        });
        status.setText("سلام! برای تشخیص گفتار آفلاین، پوشه مدل فارسی Vosk را انتخاب کن.");
    }

    private int dp(float value) { return (int) (value * getResources().getDisplayMetrics().density + 0.5f); }

    private TextView label(String value, int size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(value); t.setTextSize(size); t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        t.setGravity(Gravity.RIGHT);
        t.setTextDirection(View.TEXT_DIRECTION_RTL);
        return t;
    }

    private Button button(String text) {
        Button b = new Button(this); b.setText(text); b.setAllCaps(false); return b;
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(18), dp(18), dp(24));
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.setBackgroundColor(Color.rgb(247, 244, 250));

        ImageView profile = new ImageView(this);
        profile.setImageResource(R.drawable.hadi_profile);
        profile.setContentDescription("عکس هادی");
        profile.setScaleType(ImageView.ScaleType.CENTER_CROP);
        profile.setBackgroundColor(Color.rgb(226, 218, 235));
        LinearLayout.LayoutParams photoParams = new LinearLayout.LayoutParams(-1, dp(220));
        photoParams.bottomMargin = dp(10);
        root.addView(profile, photoParams);

        TextView title = label("شیدا", 30, Color.rgb(69, 36, 95), true);
        title.setGravity(Gravity.CENTER);
        root.addView(title, new LinearLayout.LayoutParams(-1, -2));
        TextView subtitle = label("دستیار صوتی فارسی آفلاین • نسخه ۰٫۷", 13, Color.rgb(100, 87, 110), false);
        subtitle.setGravity(Gravity.CENTER);
        root.addView(subtitle);

        status = label("در حال آماده‌سازی…", 15, Color.rgb(45, 40, 50), false);
        status.setPadding(dp(8), dp(14), dp(8), dp(12));
        root.addView(status, new LinearLayout.LayoutParams(-1, -2));

        chooseModel = button("۱. انتخاب پوشه مدل فارسی Vosk");
        chooseModel.setOnClickListener(v -> pickModel());
        root.addView(chooseModel, new LinearLayout.LayoutParams(-1, -2));

        listenButton = button("۲. شروع شنیدن");
        listenButton.setEnabled(false);
        listenButton.setOnClickListener(v -> { if (listening) stopListening(); else startListening(); });
        root.addView(listenButton, new LinearLayout.LayoutParams(-1, -2));

        wakeButton = button("۳. فعال‌سازی بیدارباش «شیدا» در پس‌زمینه");
        wakeButton.setEnabled(false);
        wakeButton.setOnClickListener(v -> toggleWakeService());
        root.addView(wakeButton, new LinearLayout.LayoutParams(-1, -2));

        commandsButton = button("۴. فرمان‌های مجاز گوشی");
        commandsButton.setOnClickListener(v -> showPhoneCommands());
        root.addView(commandsButton, new LinearLayout.LayoutParams(-1, -2));

        rootButton = button("۵. ابزارهای امن KernelSU / روت");
        rootButton.setOnClickListener(v -> showRootTools());
        root.addView(rootButton, new LinearLayout.LayoutParams(-1, -2));

        accessibilityButton = button("۶. فعال‌سازی کنترل گسترده با دسترس‌پذیری");
        accessibilityButton.setOnClickListener(v -> {
            new AlertDialog.Builder(this)
                .setTitle("دسترس‌پذیری شیدا")
                .setMessage("برای فرمان‌هایی مثل خانه، برگشت، برنامه‌های اخیر، پنل اعلان‌ها، تنظیمات سریع، پیمایش صفحه، خواندن متن قابل‌مشاهده و نوشتن در کادر انتخاب‌شده، سرویس دسترس‌پذیری باید دستی فعال شود. این دسترسی می‌تواند محتوای قابل‌مشاهدهٔ صفحه را بخواند و با رابط کاربری تعامل کند. فقط اگر به شیدا اعتماد داری فعالش کن؛ اطلاعات صفحه همچنان به‌صورت محلی پردازش می‌شود و برنامه مجوز اینترنت ندارد.")
                .setPositiveButton("بازکردن تنظیمات", (d, w) -> {
                    try { startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); }
                    catch (Exception e) { status.setText("تنظیمات دسترس‌پذیری باز نشد."); }
                })
                .setNegativeButton("فعلاً نه", null).show();
        });
        root.addView(accessibilityButton, new LinearLayout.LayoutParams(-1, -2));

        transcript = label("متن تشخیص‌داده‌شده در اینجا نمایش داده می‌شود.", 16, Color.rgb(30, 30, 30), true);
        transcript.setPadding(dp(10), dp(12), dp(10), dp(12));
        root.addView(transcript, new LinearLayout.LayoutParams(-1, -2));

        TextView chatHeader = label("گفت‌وگوی اخیر", 18, Color.rgb(69, 36, 95), true);
        chatHeader.setPadding(0, dp(12), 0, dp(4));
        root.addView(chatHeader);
        conversation = label("هنوز گفت‌وگویی ثبت نشده است.", 15, Color.rgb(45, 40, 50), false);
        conversation.setPadding(dp(12), dp(12), dp(12), dp(12));
        conversation.setBackgroundColor(Color.WHITE);
        root.addView(conversation, new LinearLayout.LayoutParams(-1, -2));

        clearButton = button("پاک کردن سابقه گفتگو");
        clearButton.setOnClickListener(v -> clearHistory());
        root.addView(clearButton, new LinearLayout.LayoutParams(-1, -2));

        TextView safety = label("نسخه ۰٫۷ آفلاین: فرمان صوتی برای تنظیمات، برنامه‌های منتخب، صدا، کنترل رابط کاربری با سرویس دسترس‌پذیری و تلاش برای کنترل وای‌فای/بلوتوث با روت. بیدارباش با گفتن «شیدا» در سرویس foreground و اعلان دائمی. اندروید ممکن است برخی کنترل‌ها و شروع خودکار پس از راه‌اندازی مجدد را محدود کند. هیچ API یا مجوز اینترنتی وجود ندارد.", 12, Color.rgb(95, 88, 100), false);
        safety.setPadding(dp(6), dp(14), dp(6), 0);
        root.addView(safety);
        scroll.addView(root);
        setContentView(scroll);
    }

    private void toggleWakeService() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            pendingWakePermission = true;
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, MIC_PERMISSION); return;
        }
        if (model == null) { status.setText("ابتدا مدل فارسی Vosk را انتخاب کن."); return; }
        try {
            if (wakeActive) {
                Intent stop = new Intent(this, WakeWordService.class).setAction(WakeWordService.ACTION_STOP);
                startService(stop);
                wakeActive = false;
                wakeButton.setText("۳. فعال‌سازی بیدارباش «شیدا» در پس‌زمینه");
                status.setText("درخواست توقف بیدارباش ارسال شد.");
            } else {
                Intent start = new Intent(this, WakeWordService.class).setAction(WakeWordService.ACTION_START);
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(start); else startService(start);
                wakeActive = true;
                wakeButton.setText("توقف بیدارباش و شنود پس‌زمینه");
                status.setText("در حال فعال‌سازی بیدارباش؛ اعلان شیدا باید ظاهر شود.");
            }
        } catch (Exception e) { status.setText("راه‌اندازی بیدارباش ناموفق بود: " + safeMessage(e)); }
    }

    @Override protected void onStart() {
        super.onStart();
        IntentFilter filter = new IntentFilter(WakeWordService.ACTION_STATUS);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(wakeReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(wakeReceiver, filter);
    }

    @Override protected void onStop() {
        try { unregisterReceiver(wakeReceiver); } catch (Exception ignored) { }
        super.onStop();
    }

    private void pickModel() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(i, PICK_MODEL);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != PICK_MODEL || result != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        try {
            getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (Exception ignored) { }
        chooseModel.setEnabled(false);
        status.setText("در حال کپی و بارگذاری مدل؛ بسته به سرعت گوشی ممکن است کمی طول بکشد…");
        new Thread(() -> {
            Model loaded = null;
            try {
                File dest = new File(getFilesDir(), "vosk-model-fa");
                deleteTree(dest);
                copyTree(DocumentFile.fromTreeUri(this, uri), dest);
                loaded = new Model(dest.getAbsolutePath());
                Model ready = loaded;
                runOnUiThread(() -> {
                    if (model != null) model.close();
                    model = ready;
                    chooseModel.setEnabled(true);
                    listenButton.setEnabled(true);
                    wakeButton.setEnabled(true);
                    status.setText("مدل فارسی آماده است. می‌توانی شنیدن دستی یا بیدارباش پس‌زمینه را فعال کنی.");
                    say("شیدا آماده است");
                });
            } catch (Exception e) {
                if (loaded != null) loaded.close();
                runOnUiThread(() -> {
                    chooseModel.setEnabled(true);
                    status.setText("بارگذاری مدل ناموفق بود. پوشه اصلی مدل Vosk را انتخاب کن. جزئیات: " + safeMessage(e));
                });
            }
        }, "shayda-model-loader").start();
    }

    private String safeMessage(Exception e) {
        String m = e.getMessage(); return m == null ? e.getClass().getSimpleName() : m;
    }

    private void copyTree(DocumentFile source, File target) throws Exception {
        if (source == null) throw new Exception("پوشه انتخاب‌شده قابل خواندن نیست.");
        if (source.isDirectory()) {
            if (!target.exists() && !target.mkdirs()) throw new Exception("ساخت پوشه مقصد ناموفق بود.");
            DocumentFile[] children = source.listFiles();
            if (children.length == 0) throw new Exception("پوشه خالی است؛ پوشه اصلی مدل را انتخاب کن.");
            for (DocumentFile child : children) {
                String name = child.getName();
                if (name == null || name.contains("..") || name.contains(File.separator)) continue;
                copyTree(child, new File(target, name));
            }
        } else {
            File parent = target.getParentFile();
            if (parent != null && !parent.exists() && !parent.mkdirs()) throw new Exception("ساخت مسیر فایل ناموفق بود.");
            try (InputStream in = getContentResolver().openInputStream(source.getUri());
                 FileOutputStream out = new FileOutputStream(target)) {
                if (in == null) throw new Exception("خواندن یکی از فایل‌های مدل ناموفق بود.");
                byte[] buffer = new byte[16384]; int n;
                while ((n = in.read(buffer)) > 0) out.write(buffer, 0, n);
            }
        }
    }

    private void deleteTree(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) { File[] children = f.listFiles(); if (children != null) for (File c : children) deleteTree(c); }
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }

    private void startListening() {
        pendingWakePermission = false;
        if (model == null) { status.setText("اول مدل فارسی Vosk را انتخاب کن."); return; }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, MIC_PERMISSION); return;
        }
        try {
            stopSpeechOnly();
            recognizer = new Recognizer(model, 16000.0f);
            speech = new SpeechService(recognizer, 16000.0f);
            speech.startListening(this);
            listening = true;
            listenButton.setText("توقف شنیدن");
            status.setText("شیدا گوش می‌دهد. برای پایان، دکمه توقف را بزن.");
        } catch (Exception e) {
            listening = false;
            status.setText("شروع میکروفون ناموفق بود: " + safeMessage(e));
            stopSpeechOnly();
        }
    }

    private void stopSpeechOnly() {
        if (speech != null) { try { speech.stop(); } catch (Exception ignored) { } try { speech.shutdown(); } catch (Exception ignored) { } speech = null; }
        if (recognizer != null) { try { recognizer.close(); } catch (Exception ignored) { } recognizer = null; }
    }

    private void stopListening() {
        listening = false; stopSpeechOnly();
        listenButton.setText("شروع شنیدن");
        status.setText("شنیدن متوقف شد. برای حفظ حریم خصوصی، میکروفون فقط هنگام فعال‌سازی دستی روشن است.");
    }

    @Override public void onResult(String result) { showResult(result); }
    @Override public void onFinalResult(String result) { showResult(result); }
    @Override public void onPartialResult(String result) { }
    @Override public void onError(Exception e) {
        runOnUiThread(() -> {
            status.setText("خطای تشخیص گفتار: " + safeMessage(e));
            listening = false; listenButton.setText("شروع شنیدن");
        });
    }
    @Override public void onTimeout() {
        runOnUiThread(() -> {
            if (listening) status.setText("مکث در شنیدن؛ اگر تمام کردی، توقف را بزن یا دوباره صحبت کن.");
        });
    }

    private void showResult(String json) {
        try {
            String text = new JSONObject(json).optString("text", "").trim();
            if (text.isEmpty()) return;
            runOnUiThread(() -> {
                transcript.setText("تو گفتی: " + text);
                appendMessage("تو", text);
                handleUserText(text);
            });
        } catch (Exception ignored) { }
    }

    private void handleUserText(String text) {
        if (handlePhoneCommand(text)) return;
        String reply = makeLocalReply(text);
        appendMessage("شیدا", reply);
        say(reply);
    }

    private void showPhoneCommands() {
        String[] options={"بازکردن تنظیمات گوشی","تنظیمات Wi‑Fi","تنظیمات بلوتوث","تنظیمات برنامه‌ها","تنظیمات صدا","تنظیمات باتری","راهنمای فرمان‌های صوتی آفلاین"};
        new AlertDialog.Builder(this).setTitle("فرمان‌های مجاز گوشی").setItems(options,(d,which)->{
            Intent i;
            if(which==6){ new AlertDialog.Builder(this).setTitle("فرمان‌های صوتی آفلاین").setMessage("بعد از فعال‌کردن بیدارباش، بگو «شیدا» و سپس یکی از این فرمان‌ها:\n\nتنظیمات گوشی را باز کن\nوای‌فای را روشن/خاموش کن\nبلوتوث را روشن/خاموش کن\nصدای گوشی را زیاد/کم کن\nصدای رسانه را قطع کن\nتنظیمات باتری را باز کن\nتنظیمات صفحه را باز کن\nدوربین را باز کن\nشماره‌گیر را باز کن\nماشین حساب را باز کن\nبرنامه تلگرام را باز کن\nبرو خانه / برگرد / برنامه‌های اخیر را باز کن\nاعلان‌ها را باز کن / تنظیمات سریع را باز کن\nصفحه را پایین ببر / صفحه را بخوان / اسکرین‌شات بگیر\nصفحه را قفل کن\nروی جست‌وجو بزن / بنویس سلام\nبخواب") .setPositiveButton("باشه",null).show(); return;}
            switch(which){case 0:i=new Intent(Settings.ACTION_SETTINGS);break;case 1:i=new Intent(Settings.ACTION_WIFI_SETTINGS);break;case 2:i=new Intent(Settings.ACTION_BLUETOOTH_SETTINGS);break;case 3:i=new Intent(Settings.ACTION_APPLICATION_SETTINGS);break;case 4:i=new Intent(Settings.ACTION_SOUND_SETTINGS);break;default:i=new Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS);}
            try { startActivity(i); appendMessage("شیدا","صفحهٔ تنظیمات انتخاب‌شده را باز کردم."); } catch(ActivityNotFoundException e){ status.setText("این صفحهٔ تنظیمات در سیستم موجود نیست."); }
        }).setNegativeButton("لغو",null).show();
    }

    private void showRootTools() {
        String[] options={"بررسی دسترسی روت (id)","نمایش نسخه اندروید (getprop)","نمایش فضای /data (df)","نمایش وضعیت باتری (dumpsys)"};
        new AlertDialog.Builder(this).setTitle("ابزارهای خواندنی KernelSU").setMessage("فقط فرمان‌های ثابت و خواندنی اجرا می‌شوند. هیچ فرمان دلخواه، تغییر سیستمی یا حذف فایل اجرا نمی‌شود.").setItems(options,(d,which)->{
            final String[] commands={"id","getprop ro.build.version.release","df -h /data","dumpsys battery"};
            new AlertDialog.Builder(this).setTitle("تأیید اجرای روت").setMessage("فرمان زیر با su اجرا شود؟\n\n"+commands[which]+"\n\nاگر مجوز روت تأیید نشود، فرمان اجرا نمی‌شود.").setPositiveButton("اجرا",(dd,ww)->runRootReadOnly(commands[which])).setNegativeButton("لغو",null).show();
        }).setNegativeButton("لغو",null).show();
    }

    private void runRootReadOnly(String command) {
        // Strict allowlist: never pass user-provided shell text.
        if (!(command.equals("id") || command.equals("getprop ro.build.version.release") || command.equals("df -h /data") || command.equals("dumpsys battery"))) { status.setText("فرمان در فهرست مجاز نیست."); return; }
        status.setText("در حال بررسی دسترسی روت…");
        new Thread(() -> {
            String output;
            try {
                Process p=Runtime.getRuntime().exec(new String[]{"su","-c",command});
                ByteArrayOutputStream out=new ByteArrayOutputStream(); InputStream in=p.getInputStream(); byte[] b=new byte[2048]; int n; while((n=in.read(b))!=-1) out.write(b,0,n);
                ByteArrayOutputStream err=new ByteArrayOutputStream(); InputStream ein=p.getErrorStream(); while((n=ein.read(b))!=-1) err.write(b,0,n);
                boolean done=p.waitFor()==0; output=new String(out.toByteArray(),java.nio.charset.StandardCharsets.UTF_8); if(!done && output.isEmpty()) output=new String(err.toByteArray(),java.nio.charset.StandardCharsets.UTF_8); if(output.trim().isEmpty()) output=done?"فرمان اجرا شد، اما خروجی نداشت.":"روت در دسترس نیست یا درخواست در KernelSU رد شد.";
            } catch(Exception e){ output="اجرای روت ناموفق بود: "+safeMessage(e); }
            final String result=output.length()>3500?output.substring(0,3500)+"…":output;
            runOnUiThread(()->new AlertDialog.Builder(this).setTitle("نتیجهٔ فرمان روت").setMessage(result).setPositiveButton("باشه",null).show());
        },"shayda-root-readonly").start();
    }

    private boolean handlePhoneCommand(String text) {
        String s=text.replace('ي','ی').replace('ك','ک').replace('‌',' ').toLowerCase(Locale.ROOT);
        if (s.contains("تنظیمات وای فای") || s.contains("تنظیمات وایفای")) { launchSetting(Settings.ACTION_WIFI_SETTINGS); return true; }
        if (s.contains("تنظیمات بلوتوث")) { launchSetting(Settings.ACTION_BLUETOOTH_SETTINGS); return true; }
        if (s.contains("تنظیمات گوشی") || s.equals("تنظیمات را باز کن")) { launchSetting(Settings.ACTION_SETTINGS); return true; }
        if (s.contains("تنظیمات صدا")) { launchSetting(Settings.ACTION_SOUND_SETTINGS); return true; }
        if (s.contains("تنظیمات باتری") || s.contains("ذخیره باتری")) { launchSetting(Settings.ACTION_BATTERY_SAVER_SETTINGS); return true; }
        if (s.contains("تنظیمات صفحه") || s.contains("روشنایی")) { launchSetting(Settings.ACTION_DISPLAY_SETTINGS); return true; }
        if (s.contains("تنظیمات برنامه") || s.contains("مدیریت برنامه")) { launchSetting(Settings.ACTION_APPLICATION_SETTINGS); return true; }
        if (s.contains("صدای گوشی را زیاد") || s.contains("صدا رو زیاد") || s.contains("ولوم بالا") || s.contains("صدای بیشتر")) {
            android.media.AudioManager a=(android.media.AudioManager)getSystemService(AUDIO_SERVICE); a.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC,android.media.AudioManager.ADJUST_RAISE,android.media.AudioManager.FLAG_SHOW_UI); replyCommand("صدای رسانه را زیاد کردم."); return true;
        }
        if (s.contains("صدای گوشی را کم") || s.contains("صدا رو کم") || s.contains("ولوم پایین") || s.contains("صدای کمتر")) {
            android.media.AudioManager a=(android.media.AudioManager)getSystemService(AUDIO_SERVICE); a.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC,android.media.AudioManager.ADJUST_LOWER,android.media.AudioManager.FLAG_SHOW_UI); replyCommand("صدای رسانه را کم کردم."); return true;
        }
        if (s.contains("بی صدا") || s.contains("سایلنت") || s.contains("قطع صدای رسانه")) {
            android.media.AudioManager a=(android.media.AudioManager)getSystemService(AUDIO_SERVICE); a.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC,android.media.AudioManager.ADJUST_MUTE,android.media.AudioManager.FLAG_SHOW_UI); replyCommand("صدای رسانه را قطع کردم."); return true;
        }
        if (s.contains("دوربین را باز") || s.equals("دوربین")) { launchVoiceIntent("android.media.action.IMAGE_CAPTURE", "دوربین را باز کردم."); return true; }
        if (s.contains("شماره گیر") || s.contains("شماره‌گیر") || s.contains("تماس را باز")) { launchVoiceIntent("android.intent.action.DIAL", "شماره‌گیر را باز کردم؛ تماس را خودت تأیید کن."); return true; }
        if (s.contains("ماشین حساب")) { launchLabeledApp("calculator", "ماشین‌حساب را باز کردم."); return true; }
        if (s.contains("وای فای را روشن") || s.contains("وای فای روشن") || s.contains("وای فای را خاموش") || s.contains("وای فای خاموش")) {
            String cmd=s.contains("خاموش")?"svc wifi disable":"svc wifi enable";
            if(runVoiceRootCommand(cmd)){replyCommand(s.contains("خاموش")?"وای‌فای را خاموش کردم.":"وای‌فای را روشن کردم.");} else {launchSetting(Settings.ACTION_WIFI_SETTINGS); replyCommand("تنظیمات وای‌فای را باز کردم؛ تغییر مستقیم ممکن است بدون روت مجاز نباشد.");} return true;
        }
        if (s.contains("بلوتوث را روشن") || s.contains("بلوتوث روشن") || s.contains("بلوتوث را خاموش") || s.contains("بلوتوث خاموش")) {
            String cmd=s.contains("خاموش")?"cmd bluetooth_manager disable":"cmd bluetooth_manager enable";
            if(runVoiceRootCommand(cmd)){replyCommand("درخواست تغییر بلوتوث اجرا شد.");} else {launchSetting(Settings.ACTION_BLUETOOTH_SETTINGS); replyCommand("تنظیمات بلوتوث را باز کردم؛ تغییر مستقیم ممکن است محدود باشد.");} return true;
        }
        return false;
    }
    private void replyCommand(String reply) { appendMessage("شیدا",reply); say(reply); }
    private void launchVoiceIntent(String action, String reply) {
        try { Intent i=new Intent(action); startActivity(i); replyCommand(reply); }
        catch(Exception e){ replyCommand("برنامهٔ موردنظر در دسترس نیست."); }
    }
    private void launchLabeledApp(String term, String reply) {
        for(android.content.pm.ApplicationInfo app:getPackageManager().getInstalledApplications(0)) {
            String label=String.valueOf(getPackageManager().getApplicationLabel(app)).toLowerCase(Locale.ROOT);
            if(label.contains(term)){Intent i=getPackageManager().getLaunchIntentForPackage(app.packageName); if(i!=null){startActivity(i);replyCommand(reply);return;}}
        }
        replyCommand("ماشین‌حسابی پیدا نکردم.");
    }
    private boolean runVoiceRootCommand(String command) {
        if(!command.equals("svc wifi enable")&&!command.equals("svc wifi disable")&&!command.equals("cmd bluetooth_manager enable")&&!command.equals("cmd bluetooth_manager disable"))return false;
        try { Process p=Runtime.getRuntime().exec(new String[]{"su","-c",command}); return p.waitFor(2,java.util.concurrent.TimeUnit.SECONDS)&&p.exitValue()==0; }
        catch(Exception e){return false;}
    }

    private void launchSetting(String action) {
        try { startActivity(new Intent(action)); String reply="صفحهٔ تنظیمات را باز کردم."; appendMessage("شیدا",reply); say(reply); }
        catch(Exception e){ String reply="بازکردن این صفحهٔ تنظیمات در این دستگاه ممکن نشد."; appendMessage("شیدا",reply); say(reply); }
    }

    /** Offline local responses; this build never connects to an online AI service. */
    private String makeLocalReply(String input) {
        String s = input.replace('ي', 'ی').replace('ك', 'ک').trim();
        String lower = s.toLowerCase(Locale.ROOT);
        if (lower.contains("سلام") || lower.contains("درود")) return "سلام! من شیدا هستم. صدات رو می‌شنوم؛ فعلاً پاسخ‌هام محلی و ساده‌اند.";
        if (lower.contains("اسمت چیه") || lower.contains("اسم تو") || lower.contains("کی هستی")) return "من شیدا، دستیار صوتی فارسی تو هستم.";
        if (lower.contains("ساعت چنده") || lower.contains("ساعت چند") || lower.contains("زمان")) return "الان ساعت " + DateFormat.getTimeInstance(DateFormat.SHORT, new Locale("fa", "IR")).format(new Date()) + " است.";
        if (lower.contains("تاریخ") || lower.contains("امروز چندمه")) return "امروز " + DateFormat.getDateInstance(DateFormat.FULL, new Locale("fa", "IR")).format(new Date()) + " است.";
        if (lower.contains("حالت چطوره") || lower.contains("خوبی")) return "ممنون که پرسیدی! آماده‌ام کمکت کنم.";
        if (lower.contains("پاک کن") || lower.contains("حذف سابقه")) return "برای پاک‌کردن سابقه، دکمه «پاک کردن سابقه گفتگو» را بزن.";
        if (lower.contains("خداحافظ") || lower.contains("فعلا") || lower.contains("فعلاً")) return "فعلاً! هر وقت خواستی دوباره دکمه شروع شنیدن رو بزن.";
        return "این جمله رو شنیدم و آفلاین ثبت کردم. در نسخهٔ کاملاً آفلاین، پاسخ‌ها بر اساس فرمان‌ها و عبارت‌های تعریف‌شده هستند و برای پاسخ آزادتر باید یک مدل زبانی محلی جداگانه روی گوشی نصب شود.";
    }

    private void appendMessage(String who, String message) {
        String stamp = DateFormat.getTimeInstance(DateFormat.SHORT, new Locale("fa", "IR")).format(new Date());
        chatText.append(who).append(" ( ").append(stamp).append(" ): ").append(message).append("\n\n");
        while (chatText.length() > 14000) chatText.delete(0, Math.min(1800, chatText.length()));
        conversation.setText(chatText.toString());
        prefs.edit().putString("history", chatText.toString()).apply();
    }

    private void restoreHistory() {
        String saved = prefs.getString("history", "");
        if (!TextUtils.isEmpty(saved)) { chatText.append(saved); conversation.setText(saved); }
    }

    private void clearHistory() {
        chatText.setLength(0); conversation.setText("هنوز گفت‌وگویی ثبت نشده است.");
        prefs.edit().remove("history").apply();
        Toast.makeText(this, "سابقه گفت‌وگو از حافظه محلی پاک شد.", Toast.LENGTH_SHORT).show();
    }

    private void say(String text) {
        if (tts != null && ttsReady) tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "shayda-utterance");
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request == MIC_PERMISSION && results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) { if (pendingWakePermission) toggleWakeService(); else startListening(); }
        else if (request == MIC_PERMISSION) status.setText("برای تشخیص گفتار، اجازه میکروفون لازم است.");
    }

    @Override protected void onDestroy() {
        listening = false; stopSpeechOnly();
        // The user-started foreground wake service is independent of Activity lifetime.
        // It is stopped only by its persistent notification or the explicit UI stop action.
        if (model != null) { try { model.close(); } catch (Exception ignored) { } }
        if (tts != null) { try { tts.stop(); tts.shutdown(); } catch (Exception ignored) { } }
        mainHandler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
