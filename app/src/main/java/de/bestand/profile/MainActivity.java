package de.bestand.profile;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Base64;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import com.google.zxing.integration.android.IntentIntegrator;
import com.google.zxing.integration.android.IntentResult;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

public class MainActivity extends Activity {

    private static final int REQ_CAMERA = 1;
    private static final int REQ_PICK = 2;
    private static final int REQ_CAM_PERM = 3;
    private static final int REQ_BT_PERM = 4;
    private Runnable afterBtPerm;
    private static final String AUTH = "de.bestand.profile.files";
    private static final String REPO = "dimitrischell89-sys/bestand-app";

    private WebView web;
    private ValueCallback<Uri[]> pending;
    private Uri cameraUri;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        web = new WebView(this);
        setContentView(web);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(true);
        s.setMediaPlaybackRequiresUserGesture(true);
        s.setTextZoom(100);

        web.addJavascriptInterface(new Bridge(), "Android");
        web.setWebViewClient(new WebViewClient());
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback,
                                             FileChooserParams params) {
                if (pending != null) pending.onReceiveValue(null);
                pending = callback;
                boolean image = false;
                String[] types = params.getAcceptTypes();
                if (types != null) for (String t : types) if (t != null && t.startsWith("image")) image = true;
                if (params.isCaptureEnabled() && image) {
                    if (openCamera()) return true;
                }
                try {
                    Intent i = params.createIntent();
                    startActivityForResult(Intent.createChooser(i, null), REQ_PICK);
                } catch (Exception e) {
                    pending = null;
                    return false;
                }
                return true;
            }
        });

        if (savedInstanceState != null) web.restoreState(savedInstanceState);
        else web.loadUrl("file:///android_asset/www/index.html");
    }

    private boolean openCamera() {
        if (checkSelfPermission(android.Manifest.permission.CAMERA) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.CAMERA}, REQ_CAM_PERM);
            return true;
        }
        return launchCamera();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == REQ_BT_PERM) {
            boolean okBt = results.length > 0 && results[0] == android.content.pm.PackageManager.PERMISSION_GRANTED;
            Runnable r = afterBtPerm;
            afterBtPerm = null;
            if (okBt && r != null) r.run();
            else js("window.onPt&&onPt({ok:false,error:'BT_PERMISSION'})");
            return;
        }
        if (requestCode != REQ_CAM_PERM) return;
        boolean ok = results.length > 0 && results[0] == android.content.pm.PackageManager.PERMISSION_GRANTED;
        if (!ok || !launchCamera()) {
            if (!ok) toast(tr("noCamPerm"));
            if (pending != null) {
                pending.onReceiveValue(null);
                pending = null;
            }
        }
    }

    private boolean launchCamera() {
        try {
            File dir = new File(getCacheDir(), "camera");
            if (!dir.exists()) dir.mkdirs();
            File f = new File(dir, "photo_" + System.currentTimeMillis() + ".jpg");
            cameraUri = FileProvider.getUriForFile(this, AUTH, f);
            Intent i = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
            i.putExtra(MediaStore.EXTRA_OUTPUT, cameraUri);
            i.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivityForResult(i, REQ_CAMERA);
            return true;
        } catch (Exception e) {
            cameraUri = null;
            return false;
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        IntentResult ir = IntentIntegrator.parseActivityResult(requestCode, resultCode, data);
        if (ir != null) {
            String c = ir.getContents();
            js("window.onScan&&onScan(" + (c == null ? "null" : JSONObject.quote(c)) + ")");
            return;
        }
        if (pending == null) return;
        Uri[] result = null;
        if (resultCode == RESULT_OK) {
            if (requestCode == REQ_CAMERA && cameraUri != null) {
                result = new Uri[]{cameraUri};
            } else if (requestCode == REQ_PICK && data != null) {
                if (data.getClipData() != null && data.getClipData().getItemCount() > 0) {
                    result = new Uri[]{data.getClipData().getItemAt(0).getUri()};
                } else if (data.getData() != null) {
                    result = new Uri[]{data.getData()};
                }
            }
        }
        pending.onReceiveValue(result);
        pending = null;
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        web.saveState(outState);
    }

    @Override
    public void onBackPressed() {
        web.evaluateJavascript("window.appBack?String(appBack()):'false'", value -> {
            if (!"\"true\"".equals(value)) {
                super.onBackPressed();
            }
        });
    }

    private long versionCode() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).getLongVersionCode();
        } catch (Exception e) {
            return 0;
        }
    }

    private String versionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "";
        }
    }

    private void js(final String code) {
        runOnUiThread(() -> web.evaluateJavascript(code, null));
    }

    private static String readAll(InputStream in) throws Exception {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
        return bo.toString("UTF-8");
    }

    private String lang = "ru";

    private String tr(String k) {
        int i = "de".equals(lang) ? 1 : "en".equals(lang) ? 2 : 0;
        String[] v;
        switch (k) {
            case "saved": v = new String[]{"Сохранено в Загрузки/Bestand: ", "Gespeichert in Download/Bestand: ", "Saved to Download/Bestand: "}; break;
            case "noInstaller": v = new String[]{"Не удалось открыть установщик: ", "Installer konnte nicht geöffnet werden: ", "Could not open installer: "}; break;
            case "send": v = new String[]{"Отправить ", "Senden: ", "Send "}; break;
            case "scanPrompt": v = new String[]{"Наведите камеру на штрихкод или QR-код", "Kamera auf Barcode oder QR-Code richten", "Point the camera at a barcode or QR code"}; break;
            case "noCamPerm": v = new String[]{"Нет доступа к камере. Разрешите его в настройках приложения.", "Kein Kamerazugriff. Bitte in den App-Einstellungen erlauben.", "No camera access. Please allow it in the app settings."}; break;
            case "noSendApp": v = new String[]{"Нет приложения для отправки", "Keine App zum Senden gefunden", "No app available for sending"}; break;
            default: v = new String[]{"Ошибка: ", "Fehler: ", "Error: "};
        }
        return v[i];
    }

    private void toast(final String msg) {
        runOnUiThread(() -> Toast.makeText(MainActivity.this, msg, Toast.LENGTH_LONG).show());
    }

    /** Called from the web page: window.Android.saveFile(name, base64, mime). */
    private class Bridge {
        @JavascriptInterface
        public boolean saveFile(String name, String b64, String mime) {
            try {
                byte[] bytes = Base64.decode(b64, Base64.DEFAULT);
                ContentResolver cr = getContentResolver();
                ContentValues v = new ContentValues();
                v.put(MediaStore.Downloads.DISPLAY_NAME, name);
                v.put(MediaStore.Downloads.MIME_TYPE, mime);
                v.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Bestand");
                Uri uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                if (uri == null) return false;
                try (OutputStream os = cr.openOutputStream(uri)) {
                    if (os == null) return false;
                    os.write(bytes);
                }
                final Uri openUri = uri;
                runOnUiThread(() -> {
                    Intent i = new Intent(Intent.ACTION_VIEW);
                    i.setDataAndType(openUri, mime);
                    i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    try {
                        startActivity(Intent.createChooser(i, name));
                    } catch (ActivityNotFoundException e) {
                        toast(tr("saved") + name);
                    }
                });
                return true;
            } catch (Exception e) {
                toast(tr("err") + e.getMessage());
                return false;
            }
        }

        private void withBt(Runnable r) {
            runOnUiThread(() -> {
                if (android.os.Build.VERSION.SDK_INT >= 31
                        && checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    afterBtPerm = r;
                    requestPermissions(new String[]{android.Manifest.permission.BLUETOOTH_CONNECT}, REQ_BT_PERM);
                } else {
                    r.run();
                }
            });
        }

        @JavascriptInterface
        public void ptStatus() {
            withBt(() -> new Thread(() -> {
                JSONObject r;
                try {
                    r = PTouch.status();
                    r.put("step", "status");
                } catch (Exception e) {
                    r = new JSONObject();
                    try {
                        r.put("ok", false);
                        r.put("step", "status");
                        r.put("error", String.valueOf(e.getMessage()));
                    } catch (Exception ignored) {
                    }
                }
                js("window.onPt&&onPt(" + r.toString() + ")");
            }).start());
        }

        @JavascriptInterface
        public void ptPrintMulti(final String json, final int widthMm) {
            withBt(() -> new Thread(() -> {
                JSONObject r = new JSONObject();
                try {
                    JSONArray arr = new JSONArray(json);
                    java.util.List<byte[]> pages = new java.util.ArrayList<>();
                    for (int i = 0; i < arr.length(); i++) pages.add(Base64.decode(arr.getString(i), Base64.DEFAULT));
                    int done = PTouch.printMulti(pages, widthMm, n -> js("window.onPtProgress&&onPtProgress(" + n + ")"));
                    r.put("ok", true);
                    r.put("step", "print");
                    r.put("done", done);
                    r.put("multi", true);
                } catch (Exception e) {
                    try {
                        String m = String.valueOf(e.getMessage());
                        int bar = m.lastIndexOf('|');
                        r.put("ok", false);
                        r.put("step", "print");
                        r.put("multi", true);
                        r.put("error", bar >= 0 ? m.substring(0, bar) : m);
                        r.put("done", bar >= 0 ? Integer.parseInt(m.substring(bar + 1)) : 0);
                    } catch (Exception ignored) {
                    }
                }
                js("window.onPt&&onPt(" + r.toString() + ")");
            }).start());
        }

        @JavascriptInterface
        public void ptPrint(final String b64, final int widthMm) {
            withBt(() -> new Thread(() -> {
                JSONObject r = new JSONObject();
                try {
                    PTouch.print(Base64.decode(b64, Base64.DEFAULT), widthMm);
                    r.put("ok", true);
                    r.put("step", "print");
                } catch (Exception e) {
                    try {
                        r.put("ok", false);
                        r.put("step", "print");
                        r.put("error", String.valueOf(e.getMessage()));
                    } catch (Exception ignored) {
                    }
                }
                js("window.onPt&&onPt(" + r.toString() + ")");
            }).start());
        }

        @JavascriptInterface
        public void scan() {
            runOnUiThread(() -> {
                try {
                    IntentIntegrator ii = new IntentIntegrator(MainActivity.this);
                    ii.setCaptureActivity(ScanActivity.class);
                    ii.setDesiredBarcodeFormats(IntentIntegrator.CODE_128, IntentIntegrator.QR_CODE, IntentIntegrator.EAN_13,
                            IntentIntegrator.EAN_8, IntentIntegrator.UPC_A, IntentIntegrator.CODE_39, IntentIntegrator.DATA_MATRIX, IntentIntegrator.ITF);
                    ii.setPrompt(tr("scanPrompt"));
                    ii.setBeepEnabled(true);
                    ii.setOrientationLocked(true);
                    ii.initiateScan();
                } catch (Exception e) {
                    toast(tr("err") + e.getMessage());
                }
            });
        }

        @JavascriptInterface
        public void setLang(String l) {
            lang = l == null ? "ru" : l;
        }

        @JavascriptInterface
        public String version() {
            return versionName();
        }

        @JavascriptInterface
        public void checkUpdate() {
            new Thread(() -> {
                JSONObject r = new JSONObject();
                try {
                    HttpURLConnection c = (HttpURLConnection) new URL(
                            "https://api.github.com/repos/" + REPO + "/releases/latest").openConnection();
                    c.setRequestProperty("Accept", "application/vnd.github+json");
                    c.setConnectTimeout(10000);
                    c.setReadTimeout(15000);
                    int code = c.getResponseCode();
                    if (code != 200) throw new Exception("HTTP " + code);
                    JSONObject o = new JSONObject(readAll(c.getInputStream()));
                    String tag = o.getString("tag_name");
                    long latest = Long.parseLong(tag.substring(tag.lastIndexOf('.') + 1));
                    String url = "";
                    JSONArray as = o.getJSONArray("assets");
                    for (int i = 0; i < as.length(); i++) {
                        JSONObject a = as.getJSONObject(i);
                        if (a.getString("name").endsWith(".apk")) url = a.getString("browser_download_url");
                    }
                    r.put("ok", true);
                    r.put("current", versionCode());
                    r.put("latest", latest);
                    r.put("name", tag.startsWith("v") ? tag.substring(1) : tag);
                    r.put("url", url);
                } catch (Exception e) {
                    try {
                        r.put("ok", false);
                        r.put("error", String.valueOf(e.getMessage()));
                    } catch (Exception ignored) {
                    }
                }
                js("window.onUpdate&&onUpdate(" + r.toString() + ")");
            }).start();
        }

        @JavascriptInterface
        public void installUpdate(final String url) {
            new Thread(() -> {
                try {
                    if (!url.startsWith("https://github.com/" + REPO + "/releases/")) throw new Exception("bad url");
                    File dir = new File(getCacheDir(), "update");
                    if (!dir.exists()) dir.mkdirs();
                    File f = new File(dir, "Bestand.apk");
                    HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                    c.setInstanceFollowRedirects(true);
                    c.setConnectTimeout(15000);
                    c.setReadTimeout(30000);
                    int code = c.getResponseCode();
                    if (code != 200) throw new Exception("HTTP " + code);
                    long total = c.getContentLengthLong();
                    try (InputStream in = c.getInputStream(); FileOutputStream os = new FileOutputStream(f)) {
                        byte[] buf = new byte[16384];
                        long done = 0;
                        int last = -1, n;
                        while ((n = in.read(buf)) > 0) {
                            os.write(buf, 0, n);
                            done += n;
                            if (total > 0) {
                                int pct = (int) (done * 100 / total);
                                if (pct != last) {
                                    last = pct;
                                    js("window.onUpdateProgress&&onUpdateProgress(" + pct + ")");
                                }
                            }
                        }
                    }
                    final Uri uri = FileProvider.getUriForFile(MainActivity.this, AUTH, f);
                    runOnUiThread(() -> {
                        Intent i = new Intent(Intent.ACTION_VIEW);
                        i.setDataAndType(uri, "application/vnd.android.package-archive");
                        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                        try {
                            startActivity(i);
                        } catch (Exception e) {
                            toast(tr("noInstaller") + e.getMessage());
                        }
                        js("window.onUpdateProgress&&onUpdateProgress(-1)");
                    });
                } catch (Exception e) {
                    js("window.onUpdateError&&onUpdateError(" + JSONObject.quote(String.valueOf(e.getMessage())) + ")");
                }
            }).start();
        }

        @JavascriptInterface
        public boolean sendFile(String name, String b64, String mime, String email, String subject) {
            try {
                byte[] bytes = Base64.decode(b64, Base64.DEFAULT);
                File dir = new File(getCacheDir(), "export");
                if (!dir.exists()) dir.mkdirs();
                File f = new File(dir, name);
                try (FileOutputStream os = new FileOutputStream(f)) {
                    os.write(bytes);
                }
                final Uri uri = FileProvider.getUriForFile(MainActivity.this, AUTH, f);
                runOnUiThread(() -> {
                    Intent i = new Intent(Intent.ACTION_SEND);
                    i.setType(mime);
                    i.putExtra(Intent.EXTRA_STREAM, uri);
                    i.putExtra(Intent.EXTRA_SUBJECT, subject);
                    i.putExtra(Intent.EXTRA_TEXT, subject);
                    if (email != null && email.contains("@")) {
                        i.putExtra(Intent.EXTRA_EMAIL, new String[]{email.trim()});
                    }
                    i.setClipData(new android.content.ClipData(new android.content.ClipDescription(name, new String[]{mime}),
                            new android.content.ClipData.Item(uri)));
                    i.putExtra(Intent.EXTRA_TITLE, name);
                    i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    try {
                        startActivity(Intent.createChooser(i, tr("send") + name));
                    } catch (Exception e) {
                        toast(tr("noSendApp"));
                    }
                });
                return true;
            } catch (Exception e) {
                toast(tr("err") + e.getMessage());
                return false;
            }
        }

        @JavascriptInterface
        public boolean shareFile(String name, String b64, String mime) {
            try {
                byte[] bytes = Base64.decode(b64, Base64.DEFAULT);
                File dir = new File(getCacheDir(), "export");
                if (!dir.exists()) dir.mkdirs();
                File f = new File(dir, name);
                try (java.io.FileOutputStream os = new java.io.FileOutputStream(f)) {
                    os.write(bytes);
                }
                final Uri uri = FileProvider.getUriForFile(MainActivity.this, AUTH, f);
                runOnUiThread(() -> {
                    Intent i = new Intent(Intent.ACTION_SEND);
                    i.setType(mime);
                    i.putExtra(Intent.EXTRA_STREAM, uri);
                    i.setClipData(new android.content.ClipData(new android.content.ClipDescription(name, new String[]{mime}),
                            new android.content.ClipData.Item(uri)));
                    i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    startActivity(Intent.createChooser(i, name));
                });
                return true;
            } catch (Exception e) {
                toast(tr("err") + e.getMessage());
                return false;
            }
        }
    }
}
