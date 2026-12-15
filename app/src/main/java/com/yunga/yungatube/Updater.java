package com.yunga.yungatube;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.widget.Toast;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * In-app updates. Every signed CI build is published as a GitHub release named
 * "build-N" (versionCode 1000+N) with the APK attached. The app compares that
 * with its own versionCode, downloads the APK and opens Android's installer;
 * Android itself checks that the new APK carries the same signature.
 */
final class Updater {
    private static final String LATEST=
        "https://api.github.com/repos/yunga18/yungatube/releases/latest";
    private static final long AUTO_EVERY_MS=6*60*60_000L;

    private Updater() {}

    private static final class Release {
        long code; String name, notes, apkUrl, sha256;
    }

    static long installedCode(Context c) {
        try {
            PackageInfo info=c.getPackageManager().getPackageInfo(c.getPackageName(),0);
            return Build.VERSION.SDK_INT>=28 ? info.getLongVersionCode() : info.versionCode;
        } catch(Exception e) { return 0; }
    }

    /** Only the stable edition is signed with the permanent key and can update itself. */
    static boolean supported(Context c) {
        return c.getPackageName().endsWith(".estable");
    }

    /** Silent check at most every few hours; shows a dialog only when there is something new. */
    static void autoCheck(Activity a) {
        if(!supported(a))return;
        android.content.SharedPreferences prefs=a.getSharedPreferences(Api.PREFS,0);
        long last=prefs.getLong("update_checked",0);
        if(System.currentTimeMillis()-last<AUTO_EVERY_MS)return;
        prefs.edit().putLong("update_checked",System.currentTimeMillis()).apply();
        check(a,false);
    }

    /** Looks for a newer build; {@code manual} also reports "you are up to date" and errors. */
    static void check(Activity a,boolean manual) {
        if(!supported(a)) {
            if(manual) new AlertDialog.Builder(a).setTitle("Actualizaciones")
                .setMessage("Esta es la edición de prueba ("+a.getPackageName()+"). Las "+
                    "actualizaciones automáticas funcionan en «YungaTube» estable.")
                .setPositiveButton("Entendido",null).show();
            return;
        }
        if(manual) toast(a,"Buscando actualizaciones...");
        new Thread(()->{
            try {
                Release r=latest();
                a.runOnUiThread(()->{
                    if(a.isFinishing() || a.isDestroyed())return;
                    if(r==null || r.code<=installedCode(a)) {
                        if(manual) toast(a,"Ya tienes la última versión ("+Ui.version(a)+")");
                        return;
                    }
                    offer(a,r);
                });
            } catch(Exception e) {
                if(manual) a.runOnUiThread(()->toast(a,"No se pudo buscar: "+e.getMessage()));
            }
        },"yungatube-update").start();
    }

    private static Release latest() throws Exception {
        HttpURLConnection c=(HttpURLConnection)new URL(LATEST).openConnection();
        try {
            c.setConnectTimeout(8000);
            c.setReadTimeout(10000);
            c.setRequestProperty("Accept","application/vnd.github+json");
            c.setRequestProperty("User-Agent","YungaTube-updater");
            int code=c.getResponseCode();
            if(code==404) return null; // no release published yet
            if(code!=200) throw new Exception("GitHub respondió "+code);
            StringBuilder body=new StringBuilder();
            try(BufferedReader in=new BufferedReader(new InputStreamReader(
                    c.getInputStream(),StandardCharsets.UTF_8))) {
                String line;
                while((line=in.readLine())!=null) body.append(line).append('\n');
            }
            JSONObject json=new JSONObject(body.toString());
            String tag=json.optString("tag_name","");
            if(!tag.matches("build-\\d+")) return null;
            Release r=new Release();
            r.code=1000+Long.parseLong(tag.substring(6));
            r.name=json.optString("name",tag);
            r.notes=json.optString("body","");
            JSONArray assets=json.optJSONArray("assets");
            if(assets!=null) for(int i=0;i<assets.length();i++) {
                JSONObject asset=assets.optJSONObject(i);
                if(asset==null || !asset.optString("name").endsWith(".apk")) continue;
                r.apkUrl=asset.optString("browser_download_url");
                String digest=asset.optString("digest","");
                if(digest.startsWith("sha256:")) r.sha256=digest.substring(7);
                break;
            }
            return r.apkUrl==null || !r.apkUrl.startsWith("https://github.com/") ? null : r;
        } finally { c.disconnect(); }
    }

    private static void offer(Activity a,Release r) {
        String notes=r.notes.replace("## ","").replace("**","").replace("`","").trim();
        if(notes.length()>900)notes=notes.substring(0,900)+"…";
        new AlertDialog.Builder(a)
            .setTitle("Nueva versión disponible")
            .setMessage(r.name+"\n\nTienes la versión "+Ui.version(a)+"."+
                (notes.isEmpty()?"":"\n\n"+notes))
            .setPositiveButton("Actualizar",(d,w)->download(a,r))
            .setNegativeButton("Más tarde",null)
            .show();
    }

    private static void download(Activity a,Release r) {
        File dir=a.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        if(dir!=null) {
            File[] old=dir.listFiles((f,name)->name.startsWith("yungatube-update"));
            if(old!=null) for(File f:old) //noinspection ResultOfMethodCallIgnored
                f.delete();
        }
        String file="yungatube-update-"+r.code+".apk";
        DownloadManager dm=(DownloadManager)a.getSystemService(Context.DOWNLOAD_SERVICE);
        DownloadManager.Request request=new DownloadManager.Request(Uri.parse(r.apkUrl))
            .setTitle("Actualización de YungaTube")
            .setMimeType("application/vnd.android.package-archive")
            .setDestinationInExternalFilesDir(a,Environment.DIRECTORY_DOWNLOADS,file)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE);
        final long id;
        try { id=dm.enqueue(request); }
        catch(Exception e) { toast(a,"No se pudo descargar: "+e.getMessage()); return; }
        AlertDialog progress=new AlertDialog.Builder(a)
            .setTitle("Descargando actualización")
            .setMessage("Preparando...")
            .setNegativeButton("Cancelar",(d,w)->dm.remove(id))
            .setCancelable(false)
            .show();
        Handler handler=new Handler(Looper.getMainLooper());
        handler.post(new Runnable() {
            @Override public void run() {
                if(a.isFinishing() || a.isDestroyed()) return;
                int status=-1; long done=0, total=0;
                try(Cursor c=dm.query(new DownloadManager.Query().setFilterById(id))) {
                    if(c!=null && c.moveToFirst()) {
                        status=c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS));
                        done=c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR));
                        total=c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES));
                    }
                }
                if(status==DownloadManager.STATUS_SUCCESSFUL) {
                    progress.dismiss();
                    File apk=dir==null?null:new File(dir,file);
                    if(r.sha256!=null && apk!=null && !r.sha256.equalsIgnoreCase(sha256(apk))) {
                        toast(a,"La descarga llegó dañada. Vuelve a intentarlo.");
                        dm.remove(id);
                        return;
                    }
                    install(a,dm.getUriForDownloadedFile(id));
                    return;
                }
                if(status==DownloadManager.STATUS_FAILED || status==-1) {
                    progress.dismiss();
                    if(status==DownloadManager.STATUS_FAILED) toast(a,"La descarga falló. Revisa tu conexión.");
                    return;
                }
                progress.setMessage(total>0
                    ? (done*100/total)+" %  ·  "+(done/1_048_576)+" de "+(total/1_048_576)+" MB"
                    : "Descargando...");
                handler.postDelayed(this,500);
            }
        });
    }

    /** Opens Android's installer; the first time Android asks to allow YungaTube to install apps. */
    static void install(Activity a,Uri apk) {
        if(apk==null){toast(a,"No se encontró el archivo descargado");return;}
        if(Build.VERSION.SDK_INT>=26 && !a.getPackageManager().canRequestPackageInstalls()) {
            new AlertDialog.Builder(a)
                .setTitle("Un permiso más (solo la primera vez)")
                .setMessage("Android necesita que permitas a YungaTube instalar sus propias "+
                    "actualizaciones. Activa «Permitir de esta fuente», vuelve atrás y pulsa "+
                    "«Instalar».")
                .setPositiveButton("Abrir ajustes",(d,w)->{
                    try {
                        a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:"+a.getPackageName())));
                    } catch(Exception e) {
                        toast(a,"Actívalo en Ajustes > Aplicaciones > YungaTube > Instalar apps desconocidas");
                    }
                    pending=apk;
                })
                .setNegativeButton("Cancelar",null).show();
            return;
        }
        Intent intent=new Intent(Intent.ACTION_VIEW)
            .setDataAndType(apk,"application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_ACTIVITY_NEW_TASK);
        try { a.startActivity(intent); }
        catch(Exception e) { toast(a,"No se pudo abrir el instalador: "+e.getMessage()); }
    }

    /** APK waiting for the "install unknown apps" permission. */
    private static Uri pending;

    /** Called from onResume: continues the install after the permission screen. */
    static void resumePending(Activity a) {
        if(pending==null || Build.VERSION.SDK_INT<26)return;
        if(!a.getPackageManager().canRequestPackageInstalls())return;
        Uri apk=pending;
        pending=null;
        new AlertDialog.Builder(a).setTitle("Instalar actualización")
            .setMessage("Permiso concedido. ¿Instalar ahora la nueva versión?")
            .setPositiveButton("Instalar",(d,w)->install(a,apk))
            .setNegativeButton("Más tarde",null).show();
    }

    private static String sha256(File file) {
        try(InputStream in=new FileInputStream(file)) {
            MessageDigest md=MessageDigest.getInstance("SHA-256");
            byte[] buf=new byte[65536];
            int n;
            while((n=in.read(buf))>0) md.update(buf,0,n);
            StringBuilder hex=new StringBuilder();
            for(byte b:md.digest()) hex.append(String.format(java.util.Locale.US,"%02x",b));
            return hex.toString();
        } catch(Exception e) { return ""; }
    }

    private static void toast(Context c,String message) {
        Toast.makeText(c,message,Toast.LENGTH_LONG).show();
    }
}
