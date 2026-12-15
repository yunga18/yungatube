package com.yunga.yungatube;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Community-submitted segments (sponsors, self-promotion, "subscribe" reminders)
 * from the SponsorBlock database. Only the first 4 characters of the video id's
 * SHA-256 hash are sent, so the server does not learn which video is watched.
 */
final class SponsorBlock {
    private static final String CATEGORIES="[\"sponsor\",\"selfpromo\",\"interaction\"]";

    private SponsorBlock() {}

    /** Segments as {startMs, endMs}, sorted by start. Empty when there are none. */
    static List<long[]> segments(String videoId) throws Exception {
        String prefix=sha256(videoId).substring(0,4);
        URL url=new URL("https://sponsor.ajay.app/api/skipSegments/"+prefix
            +"?categories="+Api.encode(CATEGORIES));
        HttpURLConnection connection=(HttpURLConnection)url.openConnection();
        List<long[]> found=new ArrayList<>();
        try {
            connection.setConnectTimeout(6000);
            connection.setReadTimeout(8000);
            connection.setRequestProperty("User-Agent","YungaTube");
            int code=connection.getResponseCode();
            if(code==404) return found; // no segments for this hash prefix
            if(code!=200) throw new Exception("SponsorBlock HTTP "+code);
            StringBuilder body=new StringBuilder();
            try(BufferedReader reader=new BufferedReader(new InputStreamReader(
                    connection.getInputStream(),StandardCharsets.UTF_8))) {
                String line;
                while((line=reader.readLine())!=null) body.append(line);
            }
            JSONArray videos=new JSONArray(body.toString());
            for(int i=0;i<videos.length();i++) {
                JSONObject video=videos.optJSONObject(i);
                if(video==null || !videoId.equals(video.optString("videoID"))) continue;
                JSONArray list=video.optJSONArray("segments");
                if(list==null) continue;
                for(int j=0;j<list.length();j++) {
                    JSONObject one=list.optJSONObject(j);
                    if(one==null || !"skip".equals(one.optString("actionType","skip"))) continue;
                    JSONArray range=one.optJSONArray("segment");
                    if(range==null || range.length()<2) continue;
                    long start=(long)(range.optDouble(0)*1000), end=(long)(range.optDouble(1)*1000);
                    if(end-start>=1000) found.add(new long[]{start,end});
                }
            }
        } finally { connection.disconnect(); }
        found.sort((a,b)->Long.compare(a[0],b[0]));
        return found;
    }

    private static String sha256(String text) throws Exception {
        byte[] hash=MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
        StringBuilder hex=new StringBuilder();
        for(byte b:hash) hex.append(String.format(java.util.Locale.US,"%02x",b));
        return hex.toString();
    }
}
