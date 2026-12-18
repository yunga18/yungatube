package com.yunga.yungatube;

import android.app.Activity;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Fetches the pictures of followed channels that have none (imported subscriptions
 * only carry an id and a name) and saves them, so the next screens show real logos.
 */
final class Avatars {
    private Avatars() {}
    private static volatile boolean running;

    /** Picture URL from a channel response (direct: authorThumbnail, Invidious: authorThumbnails). */
    static String pick(JSONObject channel) {
        String url=channel.optString("authorThumbnail","");
        if(url.startsWith("https://")) return url;
        JSONArray list=channel.optJSONArray("authorThumbnails");
        String best="";
        if(list!=null) for(int i=0;i<list.length();i++) {
            JSONObject o=list.optJSONObject(i);
            String u=o==null?"":o.optString("url","");
            if(u.startsWith("//")) u="https:"+u;
            if(u.startsWith("https://")) {
                best=u;
                if(o.optInt("width",0)>=176) break;
            }
        }
        return best;
    }

    /** Runs in the background; {@code update} is called on the UI thread as logos arrive. */
    static void fill(Activity activity,Runnable update) {
        if(running) return;
        List<String> missing=Store.missingThumbnails(activity);
        if(missing.isEmpty()) return;
        running=true;
        final android.content.Context app=activity.getApplicationContext();
        new Thread(()->{
            ExecutorService pool=Executors.newFixedThreadPool(3);
            AtomicInteger saved=new AtomicInteger();
            try {
                for(String id:missing) pool.submit(()->{
                    try {
                        JSONObject channel=Api.get(app,"/api/v1/channels/"+id).object();
                        String url=pick(channel);
                        if(url.isEmpty()) return;
                        Store.setThumbnail(app,id,url,channel.optString("author",""));
                        if(saved.incrementAndGet()%8==0) notify(activity,update);
                    } catch(Exception ignored) {}
                });
                pool.shutdown();
                pool.awaitTermination(15,TimeUnit.MINUTES);
            } catch(InterruptedException e) {
                pool.shutdownNow();
            } finally {
                running=false;
                if(saved.get()%8!=0) notify(activity,update);
            }
        },"avatars").start();
    }

    private static void notify(Activity activity,Runnable update) {
        activity.runOnUiThread(()->{
            if(!activity.isFinishing() && !activity.isDestroyed()) update.run();
        });
    }
}
