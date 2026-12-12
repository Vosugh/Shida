package ir.shayda.assistant;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.Intent;
import android.graphics.Path;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Local voice-command bridge for Android UI navigation. The user must explicitly enable it in Settings. */
public class ShaydaAccessibilityService extends AccessibilityService {
    private static volatile ShaydaAccessibilityService instance;
    private final Handler main = new Handler(Looper.getMainLooper());

    @Override public void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        AccessibilityServiceInfo info = getServiceInfo();
        if (info != null) {
            info.flags |= AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS | AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS;
            setServiceInfo(info);
        }
    }
    @Override public void onAccessibilityEvent(AccessibilityEvent event) { }
    @Override public void onInterrupt() { }
    @Override public void onDestroy() { if (instance == this) instance = null; super.onDestroy(); }

    public static boolean isAvailable() { return instance != null; }

    public static boolean isAccessibilityCommand(String input) {
        String s = normalize(input);
        return s.equals("خانه") || s.contains("برو خانه") || s.contains("صفحه اصلی") || s.equals("برگرد") || s.contains("برگرد عقب") ||
            s.contains("برنامه های اخیر") || s.contains("برنامه‌های اخیر") || s.contains("نمایش برنامه های باز") ||
            s.contains("اعلان ها را باز") || s.contains("نوار اعلان") || s.contains("تنظیمات سریع") || s.contains("پنل سریع") ||
            s.contains("صفحه را بالا ببر") || s.contains("برو بالای صفحه") || s.contains("صفحه را پایین ببر") || s.contains("برو پایین صفحه") ||
            s.contains("به پایین برو") || s.contains("به بالا برو") || s.contains("صفحه را بخوان") || s.contains("بخون صفحه") || s.contains("متن صفحه را بخوان") ||
            s.startsWith("روی ") && (s.endsWith(" بزن") || s.endsWith(" کلیک کن")) || s.startsWith("بنویس ") || s.startsWith("تایپ کن ") ||
            s.contains("صفحه را قفل کن") || s.contains("گوشی را قفل کن") || s.contains("اسکرین شات بگیر") || s.contains("عکس از صفحه بگیر");
    }

    /** Returns null for commands not handled here; all UI actions remain on-device. */
    public static String executeVoiceCommand(String input) {
        if (!isAccessibilityCommand(input)) return null;
        ShaydaAccessibilityService service = instance;
        if (service == null) return "برای این فرمان، دسترس‌پذیری شیدا را یک‌بار از تنظیمات دسترس‌پذیری اندروید فعال کن.";
        return service.runAction(normalize(input));
    }

    private String runAction(String s) {
        if (s.equals("خانه") || s.contains("برو خانه") || s.contains("صفحه اصلی")) return performGlobal(GLOBAL_ACTION_HOME, "به صفحهٔ اصلی برگشتم.");
        if (s.equals("برگرد") || s.contains("برگرد عقب")) return performGlobal(GLOBAL_ACTION_BACK, "یک مرحله برگشتم.");
        if (s.contains("برنامه های اخیر") || s.contains("برنامه‌های اخیر") || s.contains("نمایش برنامه های باز")) return performGlobal(GLOBAL_ACTION_RECENTS, "برنامه‌های اخیر را باز کردم.");
        if (s.contains("اعلان ها را باز") || s.contains("نوار اعلان")) return performGlobal(GLOBAL_ACTION_NOTIFICATIONS, "پنل اعلان‌ها را باز کردم.");
        if (s.contains("تنظیمات سریع") || s.contains("پنل سریع")) return performGlobal(GLOBAL_ACTION_QUICK_SETTINGS, "تنظیمات سریع را باز کردم.");
        if (s.contains("صفحه را قفل کن") || s.contains("گوشی را قفل کن")) {
            if (Build.VERSION.SDK_INT >= 28) return performGlobal(GLOBAL_ACTION_LOCK_SCREEN, "درخواست قفل صفحه را اجرا کردم.");
            return "قفل‌کردن صفحه با این نسخهٔ اندروید از سرویس دسترس‌پذیری پشتیبانی نمی‌شود.";
        }
        if (s.contains("اسکرین شات بگیر") || s.contains("عکس از صفحه بگیر")) {
            if (Build.VERSION.SDK_INT >= 28) return performGlobal(GLOBAL_ACTION_TAKE_SCREENSHOT, "درخواست عکس از صفحه را اجرا کردم.");
            return "گرفتن اسکرین‌شات از طریق دسترس‌پذیری به نسخهٔ جدیدتر اندروید نیاز دارد.";
        }
        if (s.contains("صفحه را بالا ببر") || s.contains("برو بالای صفحه") || s.contains("به بالا برو")) return scroll(true);
        if (s.contains("صفحه را پایین ببر") || s.contains("برو پایین صفحه") || s.contains("به پایین برو")) return scroll(false);
        if (s.contains("صفحه را بخوان") || s.contains("بخون صفحه") || s.contains("متن صفحه را بخوان")) return readScreen();
        if (s.startsWith("روی ") && (s.endsWith(" بزن") || s.endsWith(" کلیک کن"))) {
            String suffix = s.endsWith(" بزن") ? " بزن" : " کلیک کن";
            String target = s.substring(4, s.length() - suffix.length()).trim();
            if (target.isEmpty()) return "اسم دکمه یا نوشته را واضح‌تر بگو.";
            if (isSensitive(target)) return "برای ایمنی، کلیک صوتی روی گزینه‌های حساس مثل پرداخت، حذف، ارسال یا تماس انجام نمی‌دهم. خودت آن گزینه را بررسی و تأیید کن.";
            return clickText(target);
        }
        if (s.startsWith("بنویس ") || s.startsWith("تایپ کن ")) {
            String text = s.startsWith("بنویس ") ? s.substring(6).trim() : s.substring(8).trim();
            if (text.isEmpty()) return "متنی برای نوشتن نشنیدم.";
            if (text.length() > 300) return "برای جلوگیری از ورود اشتباه، متن صوتی را به ۳۰۰ نویسه محدود کردم.";
            return typeText(text);
        }
        return "این فرمان دسترس‌پذیری را اجرا نکردم.";
    }

    private boolean isSensitive(String s) {
        String[] words = {"پرداخت", "خرید", "حذف", "پاک کردن", "ارسال", "تماس", "زنگ", "انتقال", "رمز", "پسورد", "خروج از حساب", "لغو اشتراک", "تأیید نهایی", "تایید نهایی"};
        for (String w : words) if (s.contains(w)) return true;
        return false;
    }

    private String performGlobal(int action, String success) { return performGlobalAction(action) ? success : "اندروید اجازهٔ اجرای این عملیات را نداد."; }

    private String scroll(boolean up) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root != null) {
            AccessibilityNodeInfo target = findScrollable(root);
            if (target != null) {
                boolean ok = target.performAction(up ? AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD : AccessibilityNodeInfo.ACTION_SCROLL_FORWARD);
                target.recycle(); root.recycle();
                if (ok) return up ? "به بالای محتوای صفحه حرکت کردم." : "به پایین محتوای صفحه حرکت کردم.";
            } else root.recycle();
        }
        if (Build.VERSION.SDK_INT >= 24) {
            android.graphics.Point size = new android.graphics.Point();
            android.view.WindowManager wm = (android.view.WindowManager) getSystemService(WINDOW_SERVICE);
            wm.getDefaultDisplay().getRealSize(size);
            Path path = new Path();
            float x = size.x * 0.5f;
            path.moveTo(x, up ? size.y * 0.28f : size.y * 0.72f);
            path.lineTo(x, up ? size.y * 0.72f : size.y * 0.28f);
            dispatchGesture(new android.accessibilityservice.GestureDescription.Builder().addStroke(new android.accessibilityservice.GestureDescription.StrokeDescription(path, 0, 350)).build(), null, null);
            return "فرمان حرکت صفحه را فرستادم.";
        }
        return "نتوانستم محتوای صفحه را حرکت بدهم.";
    }

    private AccessibilityNodeInfo findScrollable(AccessibilityNodeInfo node) {
        if (node == null) return null;
        if (node.isScrollable()) return AccessibilityNodeInfo.obtain(node);
        for (int i=0; i<node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            AccessibilityNodeInfo found = findScrollable(child);
            if (child != null) child.recycle();
            if (found != null) return found;
        }
        return null;
    }

    private String clickText(String target) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return "صفحهٔ فعالی برای جست‌وجوی این نوشته پیدا نکردم.";
        List<AccessibilityNodeInfo> nodes = root.findAccessibilityNodeInfosByText(target);
        for (AccessibilityNodeInfo node : nodes) {
            if (node == null) continue;
            if (isSensitive(String.valueOf(node.getText()).toLowerCase(Locale.ROOT)) || isSensitive(String.valueOf(node.getContentDescription()).toLowerCase(Locale.ROOT))) { node.recycle(); continue; }
            AccessibilityNodeInfo clickable = node;
            while (clickable != null && !clickable.isClickable()) {
                AccessibilityNodeInfo parent = clickable.getParent();
                if (clickable != node) clickable.recycle();
                clickable = parent;
            }
            boolean ok = clickable != null && clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK);
            if (clickable != null && clickable != node) clickable.recycle();
            node.recycle();
            if (ok) { root.recycle(); return "روی «" + target + "» زدم."; }
        }
        root.recycle();
        return "نوشته یا دکمهٔ «" + target + "» را پیدا نکردم یا قابل کلیک نبود.";
    }

    private String typeText(String text) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return "کادر متنی فعالی پیدا نکردم. اول روی کادر موردنظر بزن.";
        AccessibilityNodeInfo focus = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (focus == null || !focus.isEditable()) { if (focus != null) focus.recycle(); root.recycle(); return "کادر نوشتن انتخاب نشده؛ اول آن را لمس کن."; }
        Bundle args = new Bundle(); args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
        boolean ok = focus.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
        focus.recycle(); root.recycle();
        return ok ? "متن را در کادر انتخاب‌شده نوشتم؛ آن را بررسی کن و خودت ارسال یا تأیید کن." : "این کادر اجازهٔ نوشتن از دسترس‌پذیری را نداد.";
    }

    private String readScreen() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return "صفحهٔ فعالی برای خواندن پیدا نکردم.";
        StringBuilder out = new StringBuilder(); collectText(root, out);
        root.recycle();
        String result = out.toString().trim();
        if (result.isEmpty()) return "متن قابل‌خواندنی در صفحه پیدا نکردم.";
        if (result.length() > 650) result = result.substring(0, 650) + "…";
        return "متن صفحه: " + result;
    }
    private void collectText(AccessibilityNodeInfo node, StringBuilder out) {
        if (node == null || out.length() > 800) return;
        CharSequence text = node.getText();
        if (text != null && text.length() > 0) { if (out.length() > 0) out.append(". "); out.append(text); }
        CharSequence desc = node.getContentDescription();
        if (desc != null && desc.length() > 0 && (text == null || !desc.toString().contentEquals(text))) { if (out.length() > 0) out.append(". "); out.append(desc); }
        for (int i=0; i<node.getChildCount() && out.length() <= 800; i++) { AccessibilityNodeInfo child = node.getChild(i); collectText(child, out); if (child != null) child.recycle(); }
    }

    private static String normalize(String input) {
        return input == null ? "" : input.replace('ي','ی').replace('ك','ک').replace('‌',' ').replaceAll("[،.!؟?]", " ").replaceAll("\\s+", " ").trim().toLowerCase(Locale.ROOT);
    }
}
