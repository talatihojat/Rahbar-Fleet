package com.rahbar.fleet;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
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
import java.io.OutputStream;
public class MainActivity extends Activity {
    private WebView web;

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
        web.addJavascriptInterface(new AndroidFileBridge(), "AndroidFile");
        web.setWebViewClient(new LocalOnlyWebViewClient());
        web.setWebChromeClient(new RahbarWebChromeClient());
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        setContentView(web);
        web.loadUrl("file:///android_asset/index.html");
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
    @Override public void onBackPressed() {
        if (web != null && web.canGoBack()) web.goBack(); else super.onBackPressed();
    }
}
