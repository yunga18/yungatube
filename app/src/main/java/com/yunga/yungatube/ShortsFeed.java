package com.yunga.yungatube;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Where the Shorts come from (used by the Shorts tab and the swipe player). */
final class ShortsFeed {
    private ShortsFeed() {}

    static final String QUERY="#shorts en español";
    /** Popular Spanish-speaking channels used when there are few subscriptions. */
    private static final String[] SEEDS={
        "@luisitocomunica","@JuegaGerman","@elrubiusOMG","@Mikecrack","@TheGrefg",
        "@Fernanfloo","@AuronPlay","@ibai","@LaCobraaa","@KarinaYJeimy"};

    /**
     * Shorts feed. YouTube's search hides Shorts in shelves that the extractor skips,
     * so the real Shorts come from the "Shorts" tab of followed channels (plus popular
     * ones), interleaved; a search fills in if that brings too little.
     */
    static JSONArray load(Context context) throws Exception{
        List<String> channels=new ArrayList<>();
        JSONArray subs=Store.subscriptions(context);
        List<String> mine=new ArrayList<>();
        for(int i=0;i<subs.length();i++){
            JSONObject sub=subs.optJSONObject(i);
            String id=sub==null?"":sub.optString("id","");
            if(id.matches("UC[A-Za-z0-9_-]{22}"))mine.add(id);
        }
        java.util.Collections.shuffle(mine);
        for(String id:mine)if(channels.size()<10)channels.add(id);
        if(Api.useDirect(context)){
            List<String> seeds=new ArrayList<>(java.util.Arrays.asList(SEEDS));
            java.util.Collections.shuffle(seeds);
            for(String seed:seeds)if(channels.size()<12)channels.add(seed);
        }
        JSONArray out=new JSONArray();
        Exception last=null;
        ExecutorService pool=Executors.newFixedThreadPool(4);
        try{
            List<Future<JSONArray>> jobs=new ArrayList<>();
            for(String channel:channels)jobs.add(pool.submit(()->{
                JSONArray items=Api.get(context,"/api/v1/channels/"+channel+"/shorts")
                    .object().optJSONArray("videos");
                return items==null?new JSONArray():items;
            }));
            List<JSONArray> lists=new ArrayList<>();
            for(Future<JSONArray> job:jobs){
                try{lists.add(job.get(40,java.util.concurrent.TimeUnit.SECONDS));}
                catch(InterruptedException e){Thread.currentThread().interrupt();throw e;}
                catch(Exception e){last=e;}
            }
            java.util.HashSet<String> seen=new java.util.HashSet<>();
            for(int j=0;j<30;j++)for(JSONArray items:lists){
                JSONObject v=items.optJSONObject(j);
                if(v==null || !seen.add(Ui.id(v)))continue;
                v.put("isShort",true);
                out.put(v);
            }
            if(out.length()<8){
                try{
                    JSONArray found=Api.get(context,"/api/v1/search?q="+Api.encode(QUERY)+"&type=video").array();
                    for(int i=0;i<found.length();i++){
                        JSONObject v=found.optJSONObject(i);
                        if(v!=null && seen.add(Ui.id(v)))out.put(v);
                    }
                }catch(Exception e){last=e;}
            }
        }finally{pool.shutdownNow();}
        if(out.length()==0 && last!=null)throw last;
        return out;
    }


    /** Next page of Shorts from search; only short, non-live videos. */
    static JSONArray more(Context context,int page) throws Exception{
        JSONArray found=Api.get(context,"/api/v1/search?q="+Api.encode(QUERY)+"&type=video&page="+page).array();
        JSONArray out=new JSONArray();
        for(int i=0;i<found.length();i++){
            JSONObject v=found.optJSONObject(i);
            if(v==null || Ui.id(v).isEmpty() || Ui.live(v))continue;
            int len=v.optInt("lengthSeconds",0);
            if(len>180)continue;
            out.put(v);
        }
        return out;
    }
}
