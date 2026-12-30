package com.seasons.musicplayer;

import android.Manifest;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;

import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.getcapacitor.BridgeActivity;

import org.json.JSONArray;
import org.json.JSONObject;

public class MainActivity extends BridgeActivity {

    private static final int REQ_AUDIO_PERMISSION = 1001;
    private boolean pendingFirstScan = true;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        WebView webView = getBridge() != null ? getBridge().getWebView() : null;
        if (webView != null) {
            webView.getSettings().setJavaScriptEnabled(true);
            webView.addJavascriptInterface(new AndroidBridge(), "AndroidBridge");
        }
    }

    private String[] requiredAudioPermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return new String[]{Manifest.permission.READ_MEDIA_AUDIO};
        }
        return new String[]{Manifest.permission.READ_EXTERNAL_STORAGE};
    }

    private boolean hasAudioPermission() {
        for (String perm : requiredAudioPermissions()) {
            if (ContextCompat.checkSelfPermission(this, perm) != PackageManager.PERMISSION_GRANTED) {
                return false;
            }
        }
        return true;
    }

    private void queryAndSendAudio(boolean isFirstScan) {
        JSONArray arr = new JSONArray();
        ContentResolver resolver = getContentResolver();
        Uri collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;

        String[] projection = {
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.DATE_ADDED
        };

        String selection = MediaStore.Audio.Media.IS_MUSIC + " != 0";
        String sortOrder = MediaStore.Audio.Media.DATE_ADDED + " DESC";

        try (Cursor cursor = resolver.query(collection, projection, selection, null, sortOrder)) {
            if (cursor != null) {
                int idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID);
                int titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE);
                int dateCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED);

                while (cursor.moveToNext()) {
                    long id = cursor.getLong(idCol);
                    String title = cursor.getString(titleCol);
                    long dateAdded = cursor.getLong(dateCol);
                    Uri contentUri = ContentUris.withAppendedId(collection, id);

                    JSONObject obj = new JSONObject();
                    obj.put("id", String.valueOf(id));
                    obj.put("title", title != null ? title : "بدون نام");
                    obj.put("uri", contentUri.toString());
                    obj.put("dateAdded", dateAdded);
                    arr.put(obj);
                }
            }
        } catch (Exception ignored) {
        }

        final String payload = arr.toString();
        runOnUiThread(() -> {
            WebView webView = getBridge() != null ? getBridge().getWebView() : null;
            if (webView != null) {
                String js = "window.onNativeAudioScan && window.onNativeAudioScan(" + payload + ");";
                webView.evaluateJavascript(js, null);
            }
        });
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_AUDIO_PERMISSION) {
            boolean granted = grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED;
            if (granted) {
                new Thread(() -> queryAndSendAudio(pendingFirstScan)).start();
            }
        }
    }

    public class AndroidBridge {

        @JavascriptInterface
        public void scanAudio(boolean isFirstScan) {
            pendingFirstScan = isFirstScan;
            if (!hasAudioPermission()) {
                ActivityCompat.requestPermissions(
                        MainActivity.this,
                        requiredAudioPermissions(),
                        REQ_AUDIO_PERMISSION
                );
                return;
            }
            new Thread(() -> queryAndSendAudio(isFirstScan)).start();
        }

        @JavascriptInterface
        public void shareAudio(String uriStr, String title) {
            if (uriStr == null || uriStr.isEmpty()) return;
            runOnUiThread(() -> {
                try {
                    Uri uri = Uri.parse(uriStr);
                    Intent intent = new Intent(Intent.ACTION_SEND);
                    intent.setType("audio/*");
                    intent.putExtra(Intent.EXTRA_STREAM, uri);
                    intent.putExtra(Intent.EXTRA_SUBJECT, title);
                    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    startActivity(Intent.createChooser(intent, "اشتراک‌گذاری آهنگ"));
                } catch (Exception ignored) {
                }
            });
        }

        @JavascriptInterface
        public void deleteAudio(String idOrUri) {
            if (idOrUri == null || idOrUri.isEmpty()) return;
            new Thread(() -> {
                try {
                    Uri targetUri = idOrUri.startsWith("content://")
                            ? Uri.parse(idOrUri)
                            : ContentUris.withAppendedId(
                                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                                    Long.parseLong(idOrUri)
                            );
                    getContentResolver().delete(targetUri, null, null);
                } catch (Exception ignored) {
                }
            }).start();
        }
    }
}
