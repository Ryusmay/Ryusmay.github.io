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
import android.widget.FrameLayout;
import android.view.View;
import android.view.WindowInsets;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

public class MainActivity extends Activity {
    private static final int PICK_FILE = 41;
    private WebView web;
    private ValueCallback<Uri[]> fileCallback;
    // Wersja strony wbudowanej w APK i wersja samego APK (podbijać przy każdym wydaniu)
    static final int WEB_BUNDLED = 6;
    static final int APK_VERSION = Flavor.CODE;
    static final String APK_NAME = Flavor.NAME;
    // Stary adres (dane z wersji 1.0–1.2) i nowy: wirtualny adres https obsługiwany w całości przez aplikację
    static final String FILE_HOME = "file:///android_asset/www/index.html";
    static final String HOST = "appassets.androidplatform.net";
    static final String HOME = "https://" + HOST + "/www/index.html";
    static final String BASE = "https://ryusmay.github.io/agromagazyn/";
    private volatile boolean checking = false, pendingReload = false;
    private long pausedAt = 0;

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
    void checkUpdates(final boolean force) {
        if (checking) return;
        long last = prefs().getLong("last", 0);
        if (!force && System.currentTimeMillis() - last < 15 * 60 * 1000L) return;
        checking = true;
        new Thread(new Runnable() { public void run() {
            String status;
            try {
                JSONObject j = new JSONObject(new String(get(BASE + "version.json?t=" + System.currentTimeMillis()), StandardCharsets.UTF_8));
                int web = j.optInt("web", 0), apk = j.optInt("apk", 0), minApk = j.optInt("minApk", 0);
                status = "aktualna";
                if (web > webVersion() && APK_VERSION >= minApk) {
                    String html = new String(get(BASE + "index.html?v=" + web + "&t=" + System.currentTimeMillis()), StandardCharsets.UTF_8);
                    if (html.length() > 50000 && html.contains("name=\"agm-web\" content=\"" + web + "\"") && html.trim().endsWith("</html>")) {
                        File f = webFile(); f.getParentFile().mkdirs();
                        File tmp = new File(f.getParentFile(), "index.tmp");
                        FileOutputStream fo = new FileOutputStream(tmp); fo.write(html.getBytes(StandardCharsets.UTF_8)); fo.close();
                        if (f.exists()) f.delete();
                        if (tmp.renameTo(f)) {
                            prefs().edit().putInt("web", web).commit();
                            pendingReload = true;
                            status = "pobrano stronę " + web;
                            js("toast('Pobrano nowszą wersję AgroMagazynu.','Odśwież',function(){AgroAndroid.reload()})");
                        } else status = "błąd zapisu pliku";
                    } else status = "pobrany plik niepełny (" + html.length() + " zn.)";
                } else if (web > webVersion()) status = "strona " + web + " wymaga nowszej aplikacji";
                if (!Flavor.PLAY && apk > APK_VERSION) {
                    String url = j.optString("apkUrl", BASE + "AgroMagazyn.apk");
                    prefs().edit().putString("apkUrl", url).apply();
                    status = "jest nowa aplikacja do pobrania";
                    js("setTimeout(function(){toast('Jest nowa wersja aplikacji do zainstalowania.','Pobierz',function(){AgroAndroid.getApk()})},6000)");
                }
            } catch (Exception e) { status = "brak połączenia (" + e.getClass().getSimpleName() + ")"; }
            prefs().edit().putLong("last", System.currentTimeMillis()).putString("status", status).apply();
            checking = false;
            js("window.agmUpd&&agmUpd()");
        }}).start();
    }

    String info() {
        try {
            JSONObject o = new JSONObject();
            o.put("apk", APK_NAME); o.put("web", webVersion());
            o.put("last", prefs().getLong("last", 0)); o.put("status", prefs().getString("status", ""));
            return o.toString();
        } catch (Exception e) { return "{}"; }
    }

    // Przeniesienie danych ze starego adresu file:// (wersje 1.0–1.2) na nowy adres
    void migrate(String json) {
        prefs().edit().putString("mig", json).putBoolean("migrated", true).commit();
        runOnUiThread(new Runnable() { public void run() { web.loadUrl(HOME); } });
    }
    String migration() { return prefs().getBoolean("migImported", false) ? "" : prefs().getString("mig", ""); }
    void migrationDone() { prefs().edit().putBoolean("migImported", true).apply(); }

    private static String mime(String path) {
        String p = path.toLowerCase();
        if (p.endsWith(".html")) return "text/html";
        if (p.endsWith(".png")) return "image/png";
        if (p.endsWith(".svg")) return "image/svg+xml";
        if (p.endsWith(".json") || p.endsWith(".webmanifest")) return "application/json";
        if (p.endsWith(".js")) return "text/javascript";
        if (p.endsWith(".css")) return "text/css";
        return "application/octet-stream";
    }

    private WebResourceResponse serve(Uri u) {
        String path = u.getPath();
        if (path == null || path.equals("/") || path.equals("/www/") || path.equals("/www")) path = "/www/index.html";
        java.util.Map<String, String> h = new java.util.HashMap<String, String>();
        h.put("Cache-Control", "no-store");
        try {
            InputStream in;
            if (path.equals("/www/index.html") && webVersion() > WEB_BUNDLED) in = new FileInputStream(webFile());
            else in = getAssets().open(path.substring(1));
            return new WebResourceResponse(mime(path), "utf-8", 200, "OK", h, in);
        } catch (Exception e) {
            return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found", h, new java.io.ByteArrayInputStream(new byte[0]));
        }
    }

    private void js(final String code) {
        runOnUiThread(new Runnable() { public void run() { if (web != null) web.evaluateJavascript("try{" + code + "}catch(e){}", null); } });
    }

    void reloadPage() { pendingReload = false; runOnUiThread(new Runnable() { public void run() { web.clearCache(false); web.loadUrl(HOME); } }); }

    void openApk() {
        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(prefs().getString("apkUrl", BASE + "AgroMagazyn.apk")))); }
        catch (Exception e) { toast("Nie można otworzyć linku"); }
    }

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        web = new WebView(this);
        // Rysowanie od krawędzi do krawędzi (wymagane od Androida 15); paski systemowe dostają zielone tło, strona margines
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF264F36);
        root.addView(web, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        setContentView(root);
        getWindow().setStatusBarColor(0x00000000);
        getWindow().setNavigationBarColor(0x00000000);
        if (Build.VERSION.SDK_INT >= 30) getWindow().setDecorFitsSystemWindows(false);
        else root.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets in) {
                if (Build.VERSION.SDK_INT >= 30) {
                    android.graphics.Insets i = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                    v.setPadding(i.left, i.top, i.right, i.bottom);
                    return WindowInsets.CONSUMED;
                }
                v.setPadding(in.getSystemWindowInsetLeft(), in.getSystemWindowInsetTop(), in.getSystemWindowInsetRight(), in.getSystemWindowInsetBottom());
                return in.consumeSystemWindowInsets();
            }
        });
        if (Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, new OnBackInvokedCallback() {
                @Override public void onBackInvoked() { if (web.canGoBack()) web.goBack(); else finish(); }
            });
        }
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
                Uri u = req.getUrl();
                if (HOST.equals(u.getHost())) return serve(u);
                return null;
            }
            @Override
            public void onPageFinished(WebView view, String url) {
                if (url != null && url.startsWith("file:")) {
                    // gdyby strona nie przekazała danych, i tak przejdź dalej (dane zostają pod starym adresem, kolejna próba przy następnym starcie)
                    web.postDelayed(new Runnable() { public void run() { if (!prefs().getBoolean("migrated", false) && web.getUrl() != null && web.getUrl().startsWith("file:")) web.loadUrl(HOME); } }, 4000);
                } else checkUpdates(false);
            }
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
                Uri u = req.getUrl();
                if ("file".equals(u.getScheme()) || HOST.equals(u.getHost())) return false;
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
        if (saved != null && prefs().getBoolean("migrated", false)) web.restoreState(saved);
        else web.loadUrl(prefs().getBoolean("migrated", false) ? HOME : FILE_HOME);
    }

    @Override
    protected void onPause() { super.onPause(); pausedAt = System.currentTimeMillis(); }

    @Override
    protected void onResume() {
        super.onResume();
        if (web == null || pausedAt == 0) return;
        if (pendingReload && System.currentTimeMillis() - pausedAt > 30000) reloadPage();
        else checkUpdates(false);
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
