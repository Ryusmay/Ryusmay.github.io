package pl.ryusmay.agromagazyn;

import android.app.Activity;
import android.content.ContentValues;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.content.SharedPreferences;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import org.json.JSONObject;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

public class MainActivity extends Activity {
    private static final int PICK_FILE = 41;
    private WebView web;
    private ValueCallback<Uri[]> fileCallback;
    // Wersja strony wbudowanej w APK i wersja samego APK (podbijać przy każdym wydaniu)
    static final int WEB_BUNDLED = 3;
    static final int APK_VERSION = 3;
    static final String HOME = "file:///android_asset/www/index.html";
    static final String BASE = "https://ryusmay.github.io/agromagazyn/";
    private boolean checked = false;

    private SharedPreferences prefs() { return getSharedPreferences("agm-update", MODE_PRIVATE); }
    private File webFile() { return new File(new File(getFilesDir(), "www"), "index.html"); }
    int webVersion() { int v = prefs().getInt("web", 0); return (v > WEB_BUNDLED && webFile().exists()) ? v : WEB_BUNDLED; }

    private static byte[] get(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(8000); c.setReadTimeout(15000); c.setUseCaches(false);
        c.setRequestProperty("Cache-Control", "no-cache");
        try {
            if (c.getResponseCode() != 200) throw new Exception("HTTP " + c.getResponseCode());
            InputStream in = c.getInputStream(); ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[16384]; int n; while ((n = in.read(buf)) > 0) bo.write(buf, 0, n); in.close();
            return bo.toByteArray();
        } finally { c.disconnect(); }
    }

    // Sprawdza w tle, czy na GitHub Pages jest nowsza wersja strony lub aplikacji
    private void checkUpdates() {
        if (checked) return; checked = true;
        new Thread(new Runnable() { public void run() {
            try {
                JSONObject j = new JSONObject(new String(get(BASE + "version.json?t=" + System.currentTimeMillis()), StandardCharsets.UTF_8));
                int web = j.optInt("web", 0), apk = j.optInt("apk", 0), minApk = j.optInt("minApk", 0);
                if (web > webVersion() && APK_VERSION >= minApk) {
                    String html = new String(get(BASE + "index.html?v=" + web), StandardCharsets.UTF_8);
                    if (html.length() > 50000 && html.contains("name=\"agm-web\" content=\"" + web + "\"") && html.trim().endsWith("</html>")) {
                        File f = webFile(); f.getParentFile().mkdirs();
                        File tmp = new File(f.getParentFile(), "index.tmp");
                        FileOutputStream fo = new FileOutputStream(tmp); fo.write(html.getBytes(StandardCharsets.UTF_8)); fo.close();
                        if (tmp.renameTo(f)) {
                            prefs().edit().putInt("web", web).apply();
                            js("toast('Pobrano nowszą wersję AgroMagazynu.','Odśwież',function(){AgroAndroid.reload()})");
                        }
                    }
                }
                if (apk > APK_VERSION) {
                    String url = j.optString("apkUrl", BASE + "AgroMagazyn.apk");
                    prefs().edit().putString("apkUrl", url).apply();
                    js("setTimeout(function(){toast('Jest nowa wersja aplikacji do zainstalowania.','Pobierz',function(){AgroAndroid.getApk()})},6000)");
                }
            } catch (Exception e) { /* brak internetu – spróbujemy przy następnym uruchomieniu */ }
        }}).start();
    }

    private void js(final String code) {
        runOnUiThread(new Runnable() { public void run() { if (web != null) web.evaluateJavascript("try{" + code + "}catch(e){}", null); } });
    }

    void reloadPage() { runOnUiThread(new Runnable() { public void run() { web.clearCache(false); web.loadUrl(HOME); } }); }

    void openApk() {
        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(prefs().getString("apkUrl", BASE + "AgroMagazyn.apk")))); }
        catch (Exception e) { toast("Nie można otworzyć linku"); }
    }

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        web = new WebView(this);
        setContentView(web);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(true);
        s.setSupportMultipleWindows(false);
        s.setTextZoom(100);
        web.addJavascriptInterface(new AgroBridge(this), "AgroAndroid");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest req) {
                // ten sam adres = te same dane; podmieniamy tylko treść strony na pobraną aktualizację
                if (req.isForMainFrame() && HOME.equals(req.getUrl().toString()) && webVersion() > WEB_BUNDLED) {
                    try { return new WebResourceResponse("text/html", "utf-8", new FileInputStream(webFile())); } catch (Exception e) { return null; }
                }
                return null;
            }
            @Override
            public void onPageFinished(WebView view, String url) { checkUpdates(); }
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
                Uri u = req.getUrl();
                if ("file".equals(u.getScheme())) return false;
                try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Exception e) { toast("Nie można otworzyć linku"); }
                return true;
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> cb, FileChooserParams params) {
                if (fileCallback != null) fileCallback.onReceiveValue(null);
                fileCallback = cb;
                Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("*/*");
                try {
                    startActivityForResult(Intent.createChooser(i, "Wybierz plik kopii zapasowej"), PICK_FILE);
                } catch (Exception e) {
                    fileCallback = null;
                    return false;
                }
                return true;
            }
        });
        if (saved != null) web.restoreState(saved);
        else web.loadUrl(HOME);
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == PICK_FILE && fileCallback != null) {
            Uri[] picked = null;
            if (result == RESULT_OK && data != null && data.getData() != null) picked = new Uri[]{data.getData()};
            fileCallback.onReceiveValue(picked);
            fileCallback = null;
        }
    }

    @Override
    public void onBackPressed() {
        if (web != null && web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (web != null) web.saveState(out);
    }

    private void toast(final String msg) {
        runOnUiThread(new Runnable() { public void run() { Toast.makeText(MainActivity.this, msg, Toast.LENGTH_LONG).show(); } });
    }

}
