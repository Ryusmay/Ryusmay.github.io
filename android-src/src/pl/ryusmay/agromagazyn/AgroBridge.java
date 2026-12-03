package pl.ryusmay.agromagazyn;

import android.app.Activity;
import android.content.ContentValues;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.webkit.JavascriptInterface;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

public class AgroBridge {
    private final Activity act;
    public AgroBridge(Activity a) { act = a; }
    @JavascriptInterface public void reload() { ((MainActivity) act).reloadPage(); }
    @JavascriptInterface public void getApk() { ((MainActivity) act).openApk(); }
    @JavascriptInterface public int webVersion() { return ((MainActivity) act).webVersion(); }
    @JavascriptInterface public String info() { return ((MainActivity) act).info(); }
    @JavascriptInterface public void checkNow() { ((MainActivity) act).checkUpdates(true); }
    @JavascriptInterface public void migrate(String json) { ((MainActivity) act).migrate(json); }
    @JavascriptInterface public String migration() { return ((MainActivity) act).migration(); }
    @JavascriptInterface public void migrationDone() { ((MainActivity) act).migrationDone(); }
        @JavascriptInterface
        public String saveFile(String name, String mime, String data) {
            try {
                byte[] bytes = data.getBytes(StandardCharsets.UTF_8);
                String safe = name.replaceAll("[^A-Za-z0-9._-]", "_");
                if (Build.VERSION.SDK_INT >= 29) {
                    ContentValues cv = new ContentValues();
                    cv.put(MediaStore.MediaColumns.DISPLAY_NAME, safe);
                    cv.put(MediaStore.MediaColumns.MIME_TYPE, mime);
                    cv.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
                    Uri uri = act.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                    OutputStream os = act.getContentResolver().openOutputStream(uri);
                    os.write(bytes);
                    os.close();
                    return "Zapisano w folderze Pobrane: " + safe;
                } else {
                    File dir = act.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
                    File f = new File(dir, safe);
                    FileOutputStream fo = new FileOutputStream(f);
                    fo.write(bytes);
                    fo.close();
                    return "Zapisano: " + f.getAbsolutePath();
                }
            } catch (Exception e) {
                return "Nie udało się zapisać pliku.";
            }
        }
    }
