package com.rahbar.drivers;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import org.json.JSONObject;
import org.vosk.Model;
import org.vosk.Recognizer;
import org.vosk.android.RecognitionListener;
import org.vosk.android.SpeechService;
import org.vosk.android.StorageService;
import java.io.OutputStream;

public class MainActivity extends Activity implements RecognitionListener {
    private static final int MIC_REQ = 7301;
    private WebView web;
    private Model model;
    private Recognizer recognizer;
    private SpeechService speech;
    private String pendingTarget = "{\"kind\":\"extra\"}";
    private boolean loading = false;
    private boolean delivered = false;
    private Runnable stopTimeout;
    private final Handler handler = new Handler(Looper.getMainLooper());
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN, WindowManager.LayoutParams.FLAG_FULLSCREEN);
        web = new WebView(this);
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setAllowFileAccess(true);
        settings.setAllowContentAccess(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        web.addJavascriptInterface(new VoiceBridge(), "RahbarVoice");
        web.addJavascriptInterface(new AndroidFileBridge(), "AndroidFile");
        web.setWebViewClient(new LocalOnlyWebViewClient());
        web.setWebChromeClient(new RahbarWebChromeClient());
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        setContentView(web);
        web.loadUrl("file:///android_asset/index.html");
    }

    private final class VoiceBridge {
        @JavascriptInterface public void start(String target) {
            pendingTarget = (target == null || target.isEmpty()) ? "{\"kind\":\"extra\"}" : target;
            runOnUiThread(() -> beginVoice());
        }
        @JavascriptInterface public void stop() { runOnUiThread(() -> stopVoice()); }
    }

    private static final int FILE_PICKER_REQ = 7302;
    private static final int FILE_SAVE_REQ = 7303;
    private ValueCallback<Uri[]> pendingFileCallback;
    private byte[] pendingSaveBytes;
    private String pendingSaveName = "rahbar-backup.rahbar";
    private String pendingSaveMime = "application/octet-stream";

    private final class AndroidFileBridge {
        @JavascriptInterface public void saveBase64(String fileName, String dataUrl) {
            runOnUiThread(() -> beginSave(fileName, dataUrl));
        }
    }

    private void beginSave(String fileName, String dataUrl) {
        try {
            if (dataUrl == null || !dataUrl.contains(",")) throw new IllegalArgumentException("داده فایل معتبر نیست");
            String meta = dataUrl.substring(0, dataUrl.indexOf(','));
            String payload = dataUrl.substring(dataUrl.indexOf(',') + 1);
            pendingSaveMime = "application/octet-stream";
            if (meta.startsWith("data:") && meta.contains(";")) pendingSaveMime = meta.substring(5, meta.indexOf(';'));
            pendingSaveBytes = Base64.decode(payload, Base64.DEFAULT);
            if (pendingSaveBytes.length == 0) throw new IllegalArgumentException("فایل خالی است");
            pendingSaveName = (fileName == null || fileName.trim().isEmpty()) ? "rahbar-backup.rahbar" : fileName;
            Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType(pendingSaveMime);
            intent.putExtra(Intent.EXTRA_TITLE, pendingSaveName);
            startActivityForResult(intent, FILE_SAVE_REQ);
        } catch (Exception e) {
            notifySaveResult(false, e.getMessage());
        }
    }

    private void notifySaveResult(boolean success, String message) {
        try {
            org.json.JSONObject result = new org.json.JSONObject();
            result.put("success", success);
            result.put("name", pendingSaveName == null ? "" : pendingSaveName);
            result.put("message", message == null ? "" : message);
            String script = "window.onAndroidFileSaved&&window.onAndroidFileSaved(" + result.toString() + ");";
            if (web != null) web.post(() -> web.evaluateJavascript(script, null));
        } catch (Exception ignored) { }
        pendingSaveBytes = null;
    }

    private void openFilePicker(ValueCallback<Uri[]> callback, WebChromeClient.FileChooserParams params) {
        if (pendingFileCallback != null) pendingFileCallback.onReceiveValue(null);
        pendingFileCallback = callback;
        try {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("*/*");
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivityForResult(intent, FILE_PICKER_REQ);
        } catch (Exception e) {
            pendingFileCallback = null;
            callback.onReceiveValue(null);
        }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == FILE_PICKER_REQ) {
            if (pendingFileCallback != null) {
                Uri[] result = (resultCode == Activity.RESULT_OK && data != null && data.getData() != null) ? new Uri[]{data.getData()} : null;
                pendingFileCallback.onReceiveValue(result);
                pendingFileCallback = null;
            }
            return;
        }
        if (requestCode == FILE_SAVE_REQ) {
            if (resultCode != Activity.RESULT_OK || data == null || data.getData() == null) {
                notifySaveResult(false, "ذخیره فایل لغو شد.");
                return;
            }
            try (OutputStream output = getContentResolver().openOutputStream(data.getData())) {
                if (output == null || pendingSaveBytes == null) throw new IllegalStateException("امکان نوشتن فایل وجود ندارد");
                output.write(pendingSaveBytes);
                output.flush();
                notifySaveResult(true, "فایل با موفقیت ذخیره شد.");
            } catch (Exception e) {
                notifySaveResult(false, e.getMessage());
            }
        }
    }

    private final class RahbarWebChromeClient extends WebChromeClient {
        @Override public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> filePathCallback, FileChooserParams fileChooserParams) {
            openFilePicker(filePathCallback, fileChooserParams);
            return true;
        }
    }

    private final class LocalOnlyWebViewClient extends WebViewClient {
        @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            String url = request.getUrl().toString();
            return !(url.startsWith("file:///android_asset/") || url.equals("about:blank"));
        }
        @Override public boolean shouldOverrideUrlLoading(WebView view, String url) {
            return !(url.startsWith("file:///android_asset/") || url.equals("about:blank"));
        }
    }
    private void beginVoice() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, MIC_REQ);
            return;
        }
        loadModelThenListen();
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == MIC_REQ) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) loadModelThenListen();
            else sendStatus("اجازه میکروفن داده نشد.");
        }
    }

    private void loadModelThenListen() {
        if (model != null) { startListening(); return; }
        if (loading) { sendStatus("مدل گفتار فارسی در حال آماده‌سازی است؛ کمی صبر کنید."); return; }
        loading = true;
        sendStatus("مدل فارسی آفلاین برای نخستین بار آماده‌سازی می‌شود؛ لطفاً صبر کنید.");
        StorageService.unpack(this, "model-fa", "vosk-model-fa",
            loaded -> { loading = false; model = loaded; startListening(); },
            error -> { loading = false; sendStatus("بارگذاری مدل آفلاین ناموفق بود: " + error.getMessage()); }
        );
    }

    private void startListening() {
        try {
            stopVoice();
            delivered = false;
            if (recognizer == null) recognizer = new Recognizer(model, 16000.0f);
            speech = new SpeechService(recognizer, 16000.0f);
            speech.startListening(this);
            sendStatus("میکروفن فعال است؛ گزارش مأموریت را بیان کنید. تشخیص کاملاً آفلاین است.");
            if (stopTimeout != null) handler.removeCallbacks(stopTimeout);
            stopTimeout = () -> {
                if (speech != null) {
                    speech.stop();
                    sendStatus("زمان ضبط پایان یافت.");
                }
            };
            handler.postDelayed(stopTimeout, 45000);
        } catch (Exception error) {
            sendStatus("شروع تشخیص صوت ناموفق بود: " + error.getMessage());
            stopVoice();
        }
    }

    private void stopVoice() {
        if (stopTimeout != null) { handler.removeCallbacks(stopTimeout); stopTimeout = null; }
        if (speech != null) { speech.stop(); speech.shutdown(); speech = null; }
    }

    private void sendStatus(String message) {
        try {
            JSONObject payload = new JSONObject().put("target", new JSONObject(pendingTarget)).put("message", message);
            String javascript = "window.onRahbarVoiceStatus&&window.onRahbarVoiceStatus(" + payload + ");";
            if (web != null) web.post(() -> web.evaluateJavascript(javascript, null));
        } catch (Exception ignored) { }
    }

    private void deliver(String hypothesis) {
        try {
            if (delivered) return;
            String text = new JSONObject(hypothesis).optString("text", "");
            if (text.trim().isEmpty()) return;
            delivered = true;
            JSONObject payload = new JSONObject().put("target", new JSONObject(pendingTarget)).put("text", text);
            String javascript = "window.onRahbarVoiceResult&&window.onRahbarVoiceResult(" + payload + ");";
            if (web != null) web.post(() -> web.evaluateJavascript(javascript, null));
            handler.postDelayed(() -> stopVoice(), 700);
        } catch (Exception error) { sendStatus("پردازش متن گفتار ناموفق بود."); }
    }

    @Override public void onPartialResult(String hypothesis) { }
    @Override public void onResult(String hypothesis) { deliver(hypothesis); }
    @Override public void onFinalResult(String hypothesis) { deliver(hypothesis); stopVoice(); }
    @Override public void onError(Exception error) { sendStatus("خطای موتور صوتی: " + error.getMessage()); handler.postDelayed(() -> stopVoice(), 100); }
    @Override public void onTimeout() { sendStatus("زمان گوش‌دادن پایان یافت؛ دوباره تلاش کنید."); stopVoice(); }

    @Override protected void onPause() { stopVoice(); super.onPause(); }
    @Override protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        stopVoice();
        if (recognizer != null) { recognizer.close(); recognizer = null; }
        if (model != null) { model.close(); model = null; }
        super.onDestroy();
    }
    @Override public void onBackPressed() {
        if (web != null && web.canGoBack()) web.goBack(); else super.onBackPressed();
    }
}
