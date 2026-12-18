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
        long code, size; String name, notes, apkUrl, sha256;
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
    /**
     * Deletes update APKs that are already installed (the file of version N is useless
     * once the app runs version N or newer), and forgets them in the downloads list.
     */
    static void cleanupInstalled(Context c) {
        try {
            long installed=installedCode(c);
            File dir=c.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
            File[] files=dir==null?null:dir.listFiles((f,name)->name.startsWith("yungatube-update-"));
            if(files==null) return;
            boolean any=false;
            for(File f:files) {
                String n=f.getName().replace("yungatube-update-","").replace(".apk","");
                long code;
                try { code=Long.parseLong(n); } catch(Exception e) { code=0; }
                if(code<=installed) { any|=f.delete(); }
            }
            if(any) {
                // Downloads finished earlier are no longer needed in the system list either.
                DownloadManager dm=(DownloadManager)c.getSystemService(Context.DOWNLOAD_SERVICE);
                android.content.SharedPreferences prefs=c.getSharedPreferences(Api.PREFS,0);
                long last=prefs.getLong("update_finished",-1);
                if(dm!=null && last>=0) try { dm.remove(last); } catch(Exception ignored) {}
                prefs.edit().remove("update_finished").apply();
            }
        } catch(Exception ignored) {}
    }

    static void autoCheck(Activity a) {
        cleanupInstalled(a);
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
            Exception last=null;
            // A few tries: a phone switching networks often fails only the first time.
            for(int attempt=0;attempt<3;attempt++) {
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
                    return;
                } catch(Exception e) {
                    last=e;
                    try { Thread.sleep(attempt==0?1500:4000); } catch(InterruptedException i) { return; }
                }
            }
            final String why=explain(last);
            if(manual) a.runOnUiThread(()->{
                if(a.isFinishing() || a.isDestroyed())return;
                new AlertDialog.Builder(a).setTitle("No se pudo buscar la actualización")
                    .setMessage(why)
                    .setPositiveButton("Reintentar",(d,w)->check(a,true))
                    .setNegativeButton("Cerrar",null).show();
            });
        },"yungatube-update").start();
    }

    /** Plain Spanish instead of Java's network errors. */
    private static String explain(Exception e) {
        if(e instanceof java.net.UnknownHostException || e instanceof java.net.ConnectException
                || e instanceof java.net.NoRouteToHostException)
            return "Sin conexión con GitHub. Revisa tu Wi-Fi o tus datos móviles e inténtalo de nuevo.";
        if(e instanceof java.net.SocketTimeoutException)
            return "GitHub tardó demasiado en responder. La conexión está lenta; inténtalo en un momento.";
        if(e instanceof javax.net.ssl.SSLException)
            return "La conexión segura con GitHub falló. Revisa que la fecha y hora del dispositivo sean correctas.";
        String m=e==null?"":String.valueOf(e.getMessage());
        if(m.contains("403") || m.contains("429"))
            return "GitHub limitó las consultas por un rato. Prueba de nuevo en unos minutos.";
        return "No se pudo comprobar si hay una versión nueva."+(m.isEmpty()?"":"\n\nDetalle: "+m);
    }

    private static Release latest() throws Exception {
        HttpURLConnection c=(HttpURLConnection)new URL(LATEST).openConnection();
        try {
            c.setConnectTimeout(15000);
            c.setReadTimeout(20000);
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
                r.size=asset.optLong("size",0);
                String digest=asset.optString("digest","");
                if(digest.startsWith("sha256:")) r.sha256=digest.substring(7);
                break;
            }
            return r.apkUrl==null || !r.apkUrl.startsWith("https://github.com/") ? null : r;
        } finally { c.disconnect(); }
    }

    private static String mb(long bytes) {
        return String.format(java.util.Locale.US,"%.1f MB",bytes/1_048_576.0);
    }

    private static void offer(Activity a,Release r) {
        String notes=r.notes.replace("## ","").replace("**","").replace("`","").trim();
        if(notes.length()>900)notes=notes.substring(0,900)+"…";
        new AlertDialog.Builder(a)
            .setTitle("Nueva versión disponible")
            .setMessage(r.name+"\nTamaño de la descarga: "+(r.size>0?mb(r.size):"desconocido")+
                "\n\nTienes la versión "+Ui.version(a)+"."+(notes.isEmpty()?"":"\n\n"+notes))
            .setPositiveButton("Actualizar",(d,w)->download(a,r))
            .setNegativeButton("Más tarde",null)
            .show();
    }

    /** Removes an earlier update download that is still queued or stuck. */
    private static void clearPrevious(Activity a,DownloadManager dm) {
        android.content.SharedPreferences prefs=a.getSharedPreferences(Api.PREFS,0);
        long old=prefs.getLong("update_download",-1);
        if(old>=0) {
            try { dm.remove(old); } catch(Exception ignored) {}
            prefs.edit().remove("update_download").apply();
        }
        File dir=a.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        File[] files=dir==null?null:dir.listFiles((f,name)->name.startsWith("yungatube-update"));
        if(files!=null) for(File f:files) //noinspection ResultOfMethodCallIgnored
            f.delete();
    }

    private static String reason(int status,int reason) {
        if(status==DownloadManager.STATUS_PENDING) return "Esperando para empezar…";
        if(status==DownloadManager.STATUS_PAUSED) {
            switch(reason) {
                case DownloadManager.PAUSED_WAITING_FOR_NETWORK:
                    return "Esperando conexión a internet… (seguirá sola al volver la conexión)";
                case DownloadManager.PAUSED_QUEUED_FOR_WIFI:
                    return "Esperando Wi-Fi… (el archivo es grande para datos móviles)";
                case DownloadManager.PAUSED_WAITING_TO_RETRY:
                    return "La conexión se cortó; reintentando…";
                default: return "En pausa…";
            }
        }
        switch(reason) {
            case DownloadManager.ERROR_INSUFFICIENT_SPACE: return "No hay espacio suficiente en el dispositivo.";
            case DownloadManager.ERROR_DEVICE_NOT_FOUND: return "No se encontró el almacenamiento.";
            case DownloadManager.ERROR_HTTP_DATA_ERROR:
            case DownloadManager.ERROR_CANNOT_RESUME: return "La conexión se cortó durante la descarga.";
            case DownloadManager.ERROR_TOO_MANY_REDIRECTS:
            case DownloadManager.ERROR_UNHANDLED_HTTP_CODE: return "GitHub no entregó el archivo.";
            default: return "La descarga falló. Revisa tu conexión.";
        }
    }

    private static void download(Activity a,Release r) {
        DownloadManager dm=(DownloadManager)a.getSystemService(Context.DOWNLOAD_SERVICE);
        clearPrevious(a,dm);
        File dir=a.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        String file="yungatube-update-"+r.code+".apk";
        DownloadManager.Request request=new DownloadManager.Request(Uri.parse(r.apkUrl))
            .setTitle("Actualización de YungaTube")
            .setDescription(r.name+(r.size>0?" · "+mb(r.size):""))
            .setMimeType("application/vnd.android.package-archive")
            .setAllowedOverMetered(true)
            .setAllowedOverRoaming(true)
            .setDestinationInExternalFilesDir(a,Environment.DIRECTORY_DOWNLOADS,file)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE);
        final long id;
        try { id=dm.enqueue(request); }
        catch(Exception e) {
            new AlertDialog.Builder(a).setTitle("No se pudo descargar")
                .setMessage(explain(e)).setPositiveButton("Cerrar",null).show();
            return;
        }
        a.getSharedPreferences(Api.PREFS,0).edit().putLong("update_download",id).apply();

        // Progress inside the app: bar, percentage, MB downloaded of total and speed.
        PaddedColumn box=new PaddedColumn(a);
        android.widget.ProgressBar bar=new android.widget.ProgressBar(a,null,
            android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        bar.setIndeterminate(true);
        android.widget.TextView text=new android.widget.TextView(a);
        text.setTextSize(15);
        text.setText("Conectando con GitHub…");
        text.setPadding(0,Ui.dp(a,12),0,0);
        box.view.addView(bar,new android.widget.LinearLayout.LayoutParams(-1,-2));
        box.view.addView(text,new android.widget.LinearLayout.LayoutParams(-1,-2));
        final boolean[] cancelled={false};
        AlertDialog progress=new AlertDialog.Builder(a)
            .setTitle("Descargando "+r.name)
            .setView(box.view)
            .setNegativeButton("Cancelar",(d,w)->{
                cancelled[0]=true;
                try { dm.remove(id); } catch(Exception ignored) {}
                a.getSharedPreferences(Api.PREFS,0).edit().remove("update_download").apply();
                toast(a,"Actualización cancelada");
            })
            .setCancelable(false)
            .show();
        Handler handler=new Handler(Looper.getMainLooper());
        final long started=android.os.SystemClock.elapsedRealtime();
        final long[] lastBytes={0}, lastChange={started}, lastTick={started};
        final double[] speed={0};
        handler.post(new Runnable() {
            @Override public void run() {
                if(cancelled[0] || a.isFinishing() || a.isDestroyed()) return;
                int status=-1, why=0; long done=0, total=0;
                try(Cursor c=dm.query(new DownloadManager.Query().setFilterById(id))) {
                    if(c!=null && c.moveToFirst()) {
                        status=c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS));
                        why=c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON));
                        done=c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR));
                        total=c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES));
                    }
                } catch(Exception ignored) {}
                if(total<=0) total=r.size;
                long now=android.os.SystemClock.elapsedRealtime();
                if(status==DownloadManager.STATUS_SUCCESSFUL) {
                    progress.dismiss();
                    a.getSharedPreferences(Api.PREFS,0).edit().remove("update_download")
                        .putLong("update_finished",id).apply();
                    File apk=dir==null?null:new File(dir,file);
                    if(r.sha256!=null && apk!=null && !r.sha256.equalsIgnoreCase(sha256(apk))) {
                        try { dm.remove(id); } catch(Exception ignored) {}
                        retryDialog(a,r,"El archivo llegó dañado.");
                        return;
                    }
                    install(a,dm.getUriForDownloadedFile(id));
                    return;
                }
                if(status==DownloadManager.STATUS_FAILED || status==-1) {
                    progress.dismiss();
                    try { dm.remove(id); } catch(Exception ignored) {}
                    retryDialog(a,r,status==-1?"La descarga se canceló.":reason(status,why));
                    return;
                }
                if(done!=lastBytes[0]) {
                    double seconds=Math.max(0.5,(now-lastTick[0])/1000.0);
                    double current=(done-lastBytes[0])/seconds;
                    speed[0]=speed[0]==0?current:speed[0]*0.7+current*0.3;
                    lastBytes[0]=done;
                    lastChange[0]=now;
                }
                lastTick[0]=now;
                StringBuilder line=new StringBuilder();
                if(status==DownloadManager.STATUS_RUNNING && total>0) {
                    int permille=(int)Math.min(1000,done*1000/total);
                    bar.setIndeterminate(false);
                    bar.setProgress(permille);
                    line.append(permille/10).append(" %  ·  ").append(mb(done)).append(" de ").append(mb(total));
                    if(speed[0]>1024) {
                        line.append("\n").append(String.format(java.util.Locale.US,"%.1f",
                            speed[0]/1_048_576.0)).append(" MB/s");
                        long left=(long)((total-done)/speed[0]);
                        if(left>0) line.append("  ·  quedan ").append(left<60?left+" s":(left/60)+" min");
                    }
                } else if(status==DownloadManager.STATUS_RUNNING) {
                    line.append("Descargando…  ").append(mb(done));
                } else {
                    bar.setIndeterminate(true);
                    line.append(reason(status,why));
                    if(total>0) line.append("\nTamaño: ").append(mb(total));
                }
                // Nothing moved for a long time: say so instead of looking frozen.
                if(now-lastChange[0]>45_000)
                    line.append("\n\nLa descarga no avanza. Puedes cancelar y volver a intentarlo.");
                text.setText(line);
                handler.postDelayed(this,500);
            }
        });
    }

    private static void retryDialog(Activity a,Release r,String why) {
        if(a.isFinishing() || a.isDestroyed()) return;
        new AlertDialog.Builder(a).setTitle("No se pudo descargar la actualización")
            .setMessage(why)
            .setPositiveButton("Reintentar",(d,w)->download(a,r))
            .setNegativeButton("Cerrar",null).show();
    }

    /** Small padded vertical container for the progress dialog. */
    private static final class PaddedColumn {
        final android.widget.LinearLayout view;
        PaddedColumn(Context c) {
            view=new android.widget.LinearLayout(c);
            view.setOrientation(android.widget.LinearLayout.VERTICAL);
            view.setPadding(Ui.dp(c,24),Ui.dp(c,16),Ui.dp(c,24),Ui.dp(c,4));
        }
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
