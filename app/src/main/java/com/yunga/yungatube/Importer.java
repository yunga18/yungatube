package com.yunga.yungatube;

import android.content.Context;
import android.net.Uri;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Reads a subscriptions export without needing a Google login:
 * Google Takeout's subscriptions.csv (also the whole Takeout .zip) or a NewPipe
 * subscriptions .json. Returns channel id → name.
 */
final class Importer {
    private Importer() {}

    private static final int MAX_BYTES=8*1024*1024;
    private static final Pattern CHANNEL=Pattern.compile("UC[A-Za-z0-9_-]{22}");

    static Map<String,String> read(Context c,Uri uri) throws Exception {
        try(InputStream raw=c.getContentResolver().openInputStream(uri)) {
            if(raw==null) throw new Exception("No se pudo abrir el archivo.");
            BufferedInputStream in=new BufferedInputStream(raw);
            in.mark(4);
            int b1=in.read(), b2=in.read();
            in.reset();
            if(b1=='P' && b2=='K') return fromZip(in);
            return parse(text(in));
        }
    }

    private static Map<String,String> fromZip(InputStream in) throws Exception {
        Map<String,String> found=new LinkedHashMap<>();
        try(ZipInputStream zip=new ZipInputStream(in)) {
            ZipEntry entry;
            while((entry=zip.getNextEntry())!=null) {
                String name=entry.getName().toLowerCase(java.util.Locale.ROOT);
                if(entry.isDirectory()) continue;
                boolean subs=name.contains("subscri") || name.contains("suscrip");
                if(subs && (name.endsWith(".csv") || name.endsWith(".json")))
                    found.putAll(parse(text(zip)));
            }
        }
        if(found.isEmpty())
            throw new Exception("El .zip no tiene un archivo de suscripciones. "+
                "En Google Takeout marca «YouTube y YouTube Music» → «suscripciones».");
        return found;
    }

    private static String text(InputStream in) throws Exception {
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        byte[] buf=new byte[16384];
        int n;
        while((n=in.read(buf))>0) {
            out.write(buf,0,n);
            if(out.size()>MAX_BYTES) throw new Exception("El archivo es demasiado grande.");
        }
        String s=new String(out.toByteArray(),StandardCharsets.UTF_8);
        return s.startsWith("\uFEFF")?s.substring(1):s;
    }

    static Map<String,String> parse(String text) throws Exception {
        Map<String,String> found=new LinkedHashMap<>();
        String t=text.trim();
        if(t.startsWith("{") || t.startsWith("[")) {
            // NewPipe: {"subscriptions":[{"url":"https://www.youtube.com/channel/UC…","name":"…"}]}
            JSONArray list=t.startsWith("[")?new JSONArray(t)
                :new JSONObject(t).optJSONArray("subscriptions");
            if(list!=null) for(int i=0;i<list.length();i++) {
                JSONObject o=list.optJSONObject(i);
                if(o==null) continue;
                Matcher m=CHANNEL.matcher(o.optString("url","")+" "+o.optString("id",""));
                if(m.find()) found.put(m.group(),o.optString("name",o.optString("title","Canal")));
            }
        } else {
            // Takeout CSV: "ID del canal,URL del canal,Título del canal" (header in any language)
            for(String line:t.split("\r?\n")) {
                List<String> cols=csv(line);
                if(cols.isEmpty()) continue;
                Matcher m=CHANNEL.matcher(cols.get(0));
                if(!m.find()) {
                    m=CHANNEL.matcher(line);
                    if(!m.find()) continue;
                }
                String name=cols.size()>=3?cols.get(2).trim():"";
                found.put(m.group(),name.isEmpty()?"Canal":name);
            }
        }
        if(found.isEmpty())
            throw new Exception("No encontramos canales en ese archivo. Elige «subscriptions.csv» "+
                "(o «suscripciones.csv») de Google Takeout, o la exportación de NewPipe.");
        return found;
    }

    private static List<String> csv(String line) {
        List<String> out=new ArrayList<>();
        StringBuilder cur=new StringBuilder();
        boolean quoted=false;
        for(int i=0;i<line.length();i++) {
            char ch=line.charAt(i);
            if(quoted) {
                if(ch=='"' && i+1<line.length() && line.charAt(i+1)=='"') {cur.append('"');i++;}
                else if(ch=='"') quoted=false;
                else cur.append(ch);
            } else if(ch=='"') quoted=true;
            else if(ch==',') {out.add(cur.toString());cur.setLength(0);}
            else cur.append(ch);
        }
        out.add(cur.toString());
        return out;
    }
}
