package ir.shayda.assistant;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.documentfile.provider.DocumentFile;

import org.json.JSONObject;
import org.vosk.Model;
import org.vosk.Recognizer;
import org.vosk.android.SpeechService;
import org.vosk.android.RecognitionListener;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.Locale;

public class MainActivity extends Activity implements RecognitionListener {
    private static final int PICK_MODEL = 41;
    private static final int MIC_PERMISSION = 42;
    private TextView status, heard;
    private Button choose, listen;
    private Model model;
    private Recognizer recognizer;
    private SpeechService speech;
    private TextToSpeech tts;
    private boolean ttsReady = false;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        buildUi();
        tts = new TextToSpeech(this, result -> {
            if (result == TextToSpeech.SUCCESS) {
                ttsReady = true;
                // Tiny Ava must be selected as Android's preferred TTS engine in system settings.
                tts.setLanguage(new Locale("fa"));
            }
        });
        status.setText("برای شروع، پوشه مدل فارسی Vosk را انتخاب کن.");
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(28, 40, 28, 28);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.setBackgroundColor(0xFFF6F3FA);

        TextView title = new TextView(this);
        title.setText("شیدا");
        title.setTextSize(32);
        title.setTextColor(0xFF45245F);
        title.setGravity(Gravity.CENTER);
        root.addView(title, new LinearLayout.LayoutParams(-1, -2));

        status = new TextView(this);
        status.setTextSize(16);
        status.setTextColor(0xFF333333);
        status.setPadding(8, 24, 8, 18);
        root.addView(status);

        choose = new Button(this);
        choose.setText("انتخاب پوشه مدل فارسی");
        choose.setOnClickListener(v -> pickModel());
        root.addView(choose, new LinearLayout.LayoutParams(-1, -2));

        listen = new Button(this);
        listen.setText("شروع شنود آزمایشی");
        listen.setEnabled(false);
        listen.setOnClickListener(v -> startListening());
        root.addView(listen, new LinearLayout.LayoutParams(-1, -2));

        heard = new TextView(this);
        heard.setText("متن تشخیص‌داده‌شده اینجا نمایش داده می‌شود.");
        heard.setTextSize(18);
        heard.setTextColor(0xFF222222);
        heard.setPadding(12, 30, 12, 12);
        root.addView(heard);

        TextView note = new TextView(this);
        note.setText("نسخه ۰٫۱ آزمایشی — شنود فقط وقتی دکمه را می‌زنی فعال است.");
        note.setTextSize(12);
        note.setTextColor(0xFF666666);
        note.setPadding(8, 24, 8, 8);
        root.addView(note);

        setContentView(root);
    }

    private void pickModel() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(i, PICK_MODEL);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == PICK_MODEL && result == RESULT_OK && data != null) {
            Uri uri = data.getData();
            try {
                getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                status.setText("در حال آماده‌سازی مدل فارسی...");
                new Thread(() -> {
                    try {
                        File dest = new File(getFilesDir(), "vosk-model-small-fa-0.42");
                        copyTree(DocumentFile.fromTreeUri(this, uri), dest);
                        Model loaded = new Model(dest.getAbsolutePath());
                        runOnUiThread(() -> {
                            model = loaded;
                            status.setText("مدل فارسی آماده است. حالا شنود آزمایشی را بزن.");
                            listen.setEnabled(true);
                            say("شیدا آماده است");
                        });
                    } catch (Exception e) {
                        runOnUiThread(() -> status.setText("خطا در بارگذاری مدل: " + e.getMessage()));
                    }
                }).start();
            } catch (Exception e) {
                status.setText("دسترسی به پوشه مدل داده نشد: " + e.getMessage());
            }
        }
    }

    private void copyTree(DocumentFile source, File target) throws Exception {
        if (source == null) throw new Exception("پوشه انتخاب‌شده خوانده نشد");
        if (source.isDirectory()) {
            if (!target.exists() && !target.mkdirs()) throw new Exception("ساخت پوشه ناموفق بود");
            for (DocumentFile child : source.listFiles()) {
                copyTree(child, new File(target, child.getName()));
            }
        } else {
            try (InputStream in = getContentResolver().openInputStream(source.getUri());
                 FileOutputStream out = new FileOutputStream(target)) {
                if (in == null) throw new Exception("خواندن فایل ناموفق بود");
                byte[] buffer = new byte[8192];
                int n;
                while ((n = in.read(buffer)) > 0) out.write(buffer, 0, n);
            }
        }
    }

    private void startListening() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, MIC_PERMISSION);
            return;
        }
        try {
            if (speech != null) { speech.stop(); speech.shutdown(); speech = null; }
            if (recognizer != null) recognizer.close();
            recognizer = new Recognizer(model, 16000.0f);
            speech = new SpeechService(recognizer, 16000.0f);
            speech.startListening(this);
            status.setText("شیدا گوش می‌دهد... برای پایان، دکمه را دوباره بزن.");
            listen.setText("توقف شنود");
            listen.setOnClickListener(v -> stopListening());
        } catch (Exception e) {
            status.setText("خطا در شروع میکروفون: " + e.getMessage());
        }
    }

    private void stopListening() {
        if (speech != null) {
            speech.stop();
            speech.shutdown();
            speech = null;
        }
        status.setText("شنود متوقف شد.");
        listen.setText("شروع شنود آزمایشی");
        listen.setOnClickListener(v -> startListening());
    }

    @Override public void onResult(String result) { showResult(result); }
    @Override public void onFinalResult(String result) { showResult(result); }
    @Override public void onPartialResult(String result) { }
    @Override public void onError(Exception e) { runOnUiThread(() -> status.setText("خطای تشخیص صدا: " + e.getMessage())); }
    @Override public void onTimeout() { }

    private void showResult(String json) {
        try {
            String text = new JSONObject(json).optString("text", "").trim();
            if (!text.isEmpty()) runOnUiThread(() -> {
                heard.setText("شنیدم: " + text);
                // Tiny Ava is used through Android's selected TTS engine.
                say("شنیدم " + text);
            });
        } catch (Exception ignored) { }
    }

    private void say(String text) {
        if (ttsReady) tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "shayda-utterance");
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request == MIC_PERMISSION && results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) startListening();
        else status.setText("برای تشخیص گفتار، اجازه میکروفون لازم است.");
    }

    @Override protected void onDestroy() {
        if (speech != null) { speech.stop(); speech.shutdown(); }
        if (recognizer != null) recognizer.close();
        if (model != null) model.close();
        if (tts != null) tts.shutdown();
        super.onDestroy();
    }
}
