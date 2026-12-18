package com.yunga.yungatube;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Mobile-first home with large thumbnails and a local library (no Google login). */
public final class MainActivity extends Activity {
    private final ExecutorService executor=Executors.newSingleThreadExecutor();
    private LinearLayout root, feed, bottom, filterRow, libraryTabs;
    private HorizontalScrollView libraryScroll;
    private ScrollView scroll;
    private ProgressBar progress;
    private EditText search;
    private LinearLayout searchBox;
    private TextView heading;
    private String tab="Inicio", selectedTopic=FOR_YOU, librarySection="Continuar viendo";
    private String lastQuery="";
    private int token=0;
    private boolean resumedOnce=false;
    private MiniPlayer mini;
    /** Section with the full-length films of La India María (María Elena Velasco). */
    private static final String INDIA_MARIA="La India María";
    private static final String[] INDIA_MARIA_QUERIES={
        "la india maria pelicula completa",
        "india maria peliculas completas en español",
        "maria elena velasco pelicula completa"};
    /** Minimum length (seconds) of results in the current feed; 0 = no filter. */
    private int minLength=0;
    /** Infinite scroll: search-based feeds load ?page=2, 3… near the end of the list. */
    private String pagedPath;
    private int nextPage=2;
    private boolean pageLoading=false, pageEnd=false;
    private final java.util.HashSet<String> shownIds=new java.util.HashSet<>();
    private LinearLayout shortsRow;
    private int shortsCount=0;
    /** In-memory feed cache so returning from a video does not re-download the feed. */
    private static final long FEED_TTL_MS=10*60_000L;
    private static final HashMap<String,Object[]> FEED_CACHE=new HashMap<>();

    @Override public void onCreate(Bundle state) {
        Ui.theme(this);
        super.onCreate(state);
        Ui.lightBars(this);
        Ui.remoteFocus(this);
        drawLayout();
        changeTab("Inicio");
        openIncoming(getIntent());
        Updater.autoCheck(this);
    }
    @Override protected void onNewIntent(Intent intent){
        super.onNewIntent(intent);
        setIntent(intent);
        openIncoming(intent);
    }
    private void openIncoming(Intent intent){
        if(intent==null || intent.getData()==null)return;
        Uri uri=intent.getData();
        String id=uri.getQueryParameter("v");
        if(id==null && "youtu.be".equals(uri.getHost()))id=uri.getLastPathSegment();
        if(id==null || !id.matches("[A-Za-z0-9_-]{11}"))return;
        JSONObject item=new JSONObject();
        try{item.put("videoId",id);item.put("title","Abriendo video...");}
        catch(Exception ignored){}
        play(item,null);
    }

    private void drawLayout(){
        root=Ui.vertical(this);
        root.setBackgroundColor(Ui.BG);
        mini=new MiniPlayer(this,root,58);
        setContentView(mini.view());
        Ui.insets(this,root);

        // App bar: logo + name, then search / refresh / settings icons.
        LinearLayout brand=Ui.horizontal(this);
        brand.setPadding(Ui.dp(this,12),Ui.dp(this,6),Ui.dp(this,4),Ui.dp(this,6));
        ImageView logo=new ImageView(this);
        logo.setImageResource(R.drawable.logo_yungatube);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        logo.setContentDescription("Logo YungaTube");
        Cards.round(logo,8,this);
        brand.addView(logo,Ui.lp(this,32,32));
        TextView word=Ui.text(this,"YungaTube",20,Ui.WHITE,true);
        word.setTypeface(android.graphics.Typeface.create("sans-serif-condensed",
            android.graphics.Typeface.BOLD));
        word.setPadding(Ui.dp(this,6),0,0,0);
        brand.addView(word,new LinearLayout.LayoutParams(0,Ui.dp(this,44),1));
        TextView searchIcon=Ui.icon(this,"⌕","Buscar");
        searchIcon.setTextSize(26);
        searchIcon.setOnClickListener(v->toggleSearch(searchBox.getVisibility()!=View.VISIBLE));
        brand.addView(searchIcon,Ui.lp(this,44,44));
        TextView refresh=Ui.icon(this,"⟳","Actualizar videos");
        refresh.setOnClickListener(v->refresh(true));
        brand.addView(refresh,Ui.lp(this,44,44));
        TextView settings=Ui.icon(this,"⚙","Ajustes de YungaTube");
        settings.setOnClickListener(v->settings());
        brand.addView(settings,Ui.lp(this,44,44));
        root.addView(brand);

        // Search field, revealed from the app bar like a typical video app.
        searchBox=Ui.horizontal(this);
        searchBox.setPadding(Ui.dp(this,12),0,Ui.dp(this,12),Ui.dp(this,8));
        search=new EditText(this);
        search.setSingleLine(true);
        search.setTextColor(Ui.WHITE);
        search.setHintTextColor(Ui.MUTED);
        search.setTextSize(15);
        search.setHint("Buscar en YouTube");
        search.setPadding(Ui.dp(this,16),0,Ui.dp(this,12),0);
        search.setBackground(Ui.background(Ui.PANEL,22,this));
        search.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        search.setOnEditorActionListener((v,action,event)->{
            if(action==EditorInfo.IME_ACTION_SEARCH){searchNow();return true;}
            return false;
        });
        searchBox.addView(search,new LinearLayout.LayoutParams(0,Ui.dp(this,42),1));
        TextView go=Ui.icon(this,"⌕","Buscar ahora");
        go.setTextColor(Ui.ON);
        go.setBackground(Ui.oval(Ui.WHITE));
        LinearLayout.LayoutParams goLp=Ui.lp(this,42,42);
        goLp.leftMargin=Ui.dp(this,8);
        searchBox.addView(go,goLp);
        go.setOnClickListener(v->searchNow());
        searchBox.setVisibility(View.GONE);
        root.addView(searchBox);

        filterRow=Ui.horizontal(this);
        filterRow.setPadding(Ui.dp(this,8),0,Ui.dp(this,12),0);
        HorizontalScrollView filters=new HorizontalScrollView(this);
        filters.setHorizontalScrollBarEnabled(false);
        filters.setFillViewport(false);
        filters.addView(filterRow);
        root.addView(filters,Ui.lp(this,-1,48));

        progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        progress.setIndeterminate(true);
        progress.setIndeterminateTintList(ColorStateList.valueOf(Ui.LIVE));
        root.addView(progress,Ui.lp(this,-1,2));

        scroll=new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setFillViewport(true);
        LinearLayout container=Ui.vertical(this);
        heading=Ui.text(this,"",20,Ui.WHITE,true);
        heading.setPadding(Ui.dp(this,14),Ui.dp(this,10),Ui.dp(this,14),Ui.dp(this,10));
        container.addView(heading);
        libraryTabs=Ui.horizontal(this);
        libraryTabs.setPadding(Ui.dp(this,12),0,Ui.dp(this,12),Ui.dp(this,12));
        libraryScroll=new HorizontalScrollView(this);
        libraryScroll.setHorizontalScrollBarEnabled(false);
        libraryScroll.setFillViewport(false);
        libraryScroll.addView(libraryTabs);
        libraryScroll.setVisibility(View.GONE);
        container.addView(libraryScroll);
        feed=Ui.vertical(this);
        container.addView(feed);
        scroll.addView(container);
        scroll.setOnScrollChangeListener((v,x,y,ox,oy)->{
            View child=scroll.getChildAt(0);
            if(child!=null && y+scroll.getHeight()>=child.getHeight()-Ui.dp(this,900))loadMorePage();
        });
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));

        root.addView(Ui.divider(this),Ui.lp(this,-1,1));
        bottom=Ui.horizontal(this);
        bottom.setBackgroundColor(Ui.BG);
        bottom.setPadding(0,Ui.dp(this,4),0,Ui.dp(this,4));
        root.addView(bottom);
        tabs();
    }

    private void toggleSearch(boolean show){
        searchBox.setVisibility(show?View.VISIBLE:View.GONE);
        InputMethodManager ime=(InputMethodManager)getSystemService(Context.INPUT_METHOD_SERVICE);
        if(show){
            search.requestFocus();
            ime.showSoftInput(search,InputMethodManager.SHOW_IMPLICIT);
        }else ime.hideSoftInputFromWindow(search.getWindowToken(),0);
    }

    private void tabs(){
        bottom.removeAllViews();
        String[][] tabs={
            {"Inicio","⌂"},{"Shorts","▶"},{"Seguidos","▤"},
            {"Biblioteca","☰"},{"Descargas","⤓"}
        };
        for(String[] pair:tabs){
            boolean active=pair[0].equals(tab);
            LinearLayout item=Ui.vertical(this);
            item.setGravity(Gravity.CENTER);
            TextView icon=Ui.text(this,pair[1],21,active?Ui.WHITE:Ui.MUTED,active);
            icon.setGravity(Gravity.CENTER);
            item.addView(icon);
            TextView label=Ui.text(this,pair[0],10,active?Ui.WHITE:Ui.MUTED,active);
            label.setGravity(Gravity.CENTER);
            label.setPadding(0,Ui.dp(this,3),0,0);
            item.addView(label);
            item.setContentDescription(pair[0]);
            item.setOnClickListener(v->changeTab(pair[0]));
            bottom.addView(item,new LinearLayout.LayoutParams(0,Ui.dp(this,50),1));
        }
    }

    private void changeTab(String next){
        tab=next;
        tabs();
        refresh(false);
        scroll.scrollTo(0,0);
    }

    private void topics(){
        filterRow.removeAllViews();
        if(!"Inicio".equals(tab)){
            ((View)filterRow.getParent()).setVisibility(View.GONE);
            return;
        }
        ((View)filterRow.getParent()).setVisibility(View.VISIBLE);
        String[] names={FOR_YOU,"Todo",INDIA_MARIA,"Música","Videojuegos","En vivo","Noticias","Tecnología",
            "Ciencia","Matemáticas","Deportes","Comedia"};
        for(String name:names){
            TextView chip=Ui.pill(this,name,name.equals(selectedTopic));
            LinearLayout.LayoutParams p=Ui.lp(this,-2,34);
            p.leftMargin=Ui.dp(this,6);
            filterRow.addView(chip,p);
            chip.setOnClickListener(v->{selectedTopic=name;refresh(false);scroll.scrollTo(0,0);});
        }
    }

    private interface Loader{JSONArray run() throws Exception;}
    private void load(String key,boolean force,Loader loader){
        final int current=++token;
        // Source can change in settings, so it is part of the cache key.
        final String cacheKey=(Api.useDirect(this)?"direct|":Api.configured(this)+"|")+key;
        Object[] hit;
        synchronized(FEED_CACHE){hit=FEED_CACHE.get(cacheKey);}
        if(!force && hit!=null && System.currentTimeMillis()-(Long)hit[0]<FEED_TTL_MS){
            progress.setVisibility(View.GONE);
            cards((JSONArray)hit[1]);
            return;
        }
        feed.removeAllViews();
        progress.setVisibility(View.VISIBLE);
        TextView loading=Ui.text(this,"Buscando videos...",14,Ui.MUTED,false);
        loading.setPadding(Ui.dp(this,16),Ui.dp(this,25),0,0);
        feed.addView(loading);
        executor.execute(()->{
            try{
                JSONArray videos=loader.run();
                if(videos!=null && videos.length()>0)synchronized(FEED_CACHE){
                    FEED_CACHE.put(cacheKey,new Object[]{System.currentTimeMillis(),videos});
                }
                runOnUiThread(()->{
                    if(current!=token || isFinishing() || isDestroyed())return;
                    progress.setVisibility(View.GONE);
                    cards(videos);
                });
            }catch(Exception e){
                runOnUiThread(()->{
                    if(current!=token || isFinishing() || isDestroyed())return;
                    progress.setVisibility(View.GONE);
                    empty("No se pudieron cargar los videos.\n"+e.getMessage()+
                        "\n\nPrueba actualizar, otra búsqueda o cambiar la fuente en ⚙.");
                });
            }
        });
    }

    private void refresh(boolean force){
        pagedPath=null;
        minLength=0;
        nextPage=2;
        pageEnd=false;
        pageLoading=false;
        topics();
        heading.setVisibility(View.VISIBLE);
        libraryTabs.removeAllViews();
        libraryScroll.setVisibility("Biblioteca".equals(tab)?View.VISIBLE:View.GONE);
        switch(tab){
            case "Inicio":
                heading.setVisibility(View.GONE);
                String topic=selectedTopic;
                if(INDIA_MARIA.equals(topic)){
                    heading.setText("Películas completas de La India María");
                    heading.setVisibility(View.VISIBLE);
                    minLength=45*60;
                    pagedPath="/api/v1/search?q="+Api.encode(INDIA_MARIA_QUERIES[0])+"&type=video";
                    load("topic:"+topic,force,this::indiaMaria);
                }else if(FOR_YOU.equals(topic)){
                    JSONArray h=Store.list(this,"history");
                    String last=h.length()>0?Ui.id(h.optJSONObject(0)):"";
                    load("foryou:"+last+"|"+Store.subscriptions(this).length(),force,this::forYou);
                }else if("Todo".equals(topic)){
                    load("trending",force,()->Api.get(this,"/api/v1/trending?region=EC").array());
                }else{
                    String q="En vivo".equals(topic)?"en vivo ahora":topic;
                    pagedPath="/api/v1/search?q="+Api.encode(q)+"&type=video";
                    final String path=pagedPath;
                    load("topic:"+topic,force,()->Api.get(this,path).array());
                }
                break;
            case "Shorts":
                heading.setText("Shorts");
                // More pages come from a search; the first screen from channels' Shorts tabs.
                pagedPath="/api/v1/search?q="+Api.encode(SHORTS_QUERY)+"&type=video";
                load("shorts",force,this::shortsFeed);
                break;
            case "Seguidos":
                heading.setText("Tus suscripciones");
                if(Store.subscriptions(this).length()==0){
                    ++token;
                    progress.setVisibility(View.GONE);
                    empty("Cuando sigas canales aparecerán sus videos aquí.\nNo necesitas iniciar sesión.\n\n"+
                        "¿Ya sigues canales en YouTube? Tráelos con tu archivo de Google Takeout.");
                    TextView importButton=Ui.pill(this,"⇩ Importar suscripciones de YouTube",true);
                    importButton.setGravity(Gravity.CENTER);
                    importButton.setOnClickListener(v->importHelp());
                    LinearLayout.LayoutParams ip=Ui.lp(this,-2,40);
                    ip.gravity=Gravity.CENTER_HORIZONTAL;
                    feed.addView(importButton,ip);
                } else {
                    load("followed:"+Store.subscriptions(this).toString(),force,this::followed);
                }
                break;
            case "Biblioteca":
                heading.setText("Tu biblioteca");
                libraryPicker();
                library();
                break;
            case "Descargas":
                heading.setText("Descargas sin conexión");
                downloads();
                break;
            case "Buscar":
                heading.setText("Resultados: "+lastQuery);
                String query=lastQuery;
                pagedPath="/api/v1/search?q="+Api.encode(query)+"&type=video";
                final String searchPath=pagedPath;
                load("search:"+query,force,()->Api.get(this,searchPath).array());
                break;
        }
    }

    private void searchNow(){
        String query=search.getText().toString().trim();
        if(query.isEmpty()){search.setError("Escribe qué deseas buscar");return;}
        lastQuery=query;
        toggleSearch(false);
        changeTab("Buscar");
    }

    /**
     * Several searches combined, keeping only full-length films (45 min or more),
     * so trailers and short clips do not fill the section.
     */
    private JSONArray indiaMaria() throws Exception{
        JSONArray out=new JSONArray();
        java.util.HashSet<String> seen=new java.util.HashSet<>();
        Exception last=null;
        for(String q:INDIA_MARIA_QUERIES){
            JSONArray found;
            try{found=Api.get(this,"/api/v1/search?q="+Api.encode(q)+"&type=video").array();}
            catch(Exception e){last=e;continue;}
            for(int i=0;i<found.length();i++){
                JSONObject v=found.optJSONObject(i);
                if(v==null || Ui.live(v) || v.optInt("lengthSeconds",0)<45*60)continue;
                if(seen.add(Ui.id(v)))out.put(v);
            }
        }
        if(out.length()==0 && last!=null)throw last;
        return out;
    }

    static final String FOR_YOU="Para ti";
    private static final int PICK_SUBSCRIPTIONS=41;

    /**
     * Local "Para ti": what YouTube recommends next to the videos you watched lately,
     * plus new uploads of your channels, ranked by how often you watch each channel.
     * Everything stays on the phone; no Google account is involved.
     */
    private JSONArray forYou() throws Exception{
        JSONArray history=Store.list(this,"history"), subs=Store.subscriptions(this);
        java.util.HashSet<String> watched=new java.util.HashSet<>(), subIds=new java.util.HashSet<>();
        HashMap<String,Integer> likes=new HashMap<>();
        List<String> recent=new ArrayList<>(), older=new ArrayList<>();
        for(int i=0;i<history.length();i++){
            JSONObject o=history.optJSONObject(i);
            String id=o==null?"":Ui.id(o);
            if(id.isEmpty())continue;
            watched.add(id);
            String author=o.optString("authorId","");
            if(!author.isEmpty())likes.put(author,likes.getOrDefault(author,0)+1);
            if(recent.size()<4)recent.add(id); else if(i<60)older.add(id);
        }
        java.util.Collections.shuffle(older);
        List<String> seeds=new ArrayList<>(recent);
        for(int i=0;i<Math.min(2,older.size());i++)seeds.add(older.get(i));
        List<String> channels=new ArrayList<>();
        for(int i=0;i<subs.length();i++){
            JSONObject o=subs.optJSONObject(i);
            String id=o==null?"":o.optString("id","");
            if(id.matches("UC[A-Za-z0-9_-]{22}"))channels.add(id);
        }
        subIds.addAll(channels);
        java.util.Collections.shuffle(channels);
        if(channels.size()>5)channels=new ArrayList<>(channels.subList(0,5));
        // Channels you watch a lot without following them.
        List<java.util.Map.Entry<String,Integer>> fav=new ArrayList<>(likes.entrySet());
        fav.sort((a,b)->b.getValue()-a.getValue());
        for(java.util.Map.Entry<String,Integer> e:fav){
            if(channels.size()>=7 || e.getValue()<2)break;
            if(!subIds.contains(e.getKey()) && e.getKey().matches("UC[A-Za-z0-9_-]{22}"))channels.add(e.getKey());
        }
        HashMap<String,Double> score=new HashMap<>();
        HashMap<String,JSONObject> videos=new HashMap<>();
        Exception last=null;
        ExecutorService pool=Executors.newFixedThreadPool(4);
        try{
            List<Future<JSONArray>> jobs=new ArrayList<>();
            List<Double> weights=new ArrayList<>();
            for(int k=0;k<seeds.size();k++){
                String seed=seeds.get(k);
                jobs.add(pool.submit(()->{
                    JSONArray r=Api.get(this,"/api/v1/videos/"+seed).object().optJSONArray("recommendedVideos");
                    return r==null?new JSONArray():r;
                }));
                weights.add(k<recent.size()?6.0-k:3.0);
            }
            int channelJobs=jobs.size();
            for(String channel:channels){
                jobs.add(pool.submit(()->{
                    JSONArray r=Api.get(this,"/api/v1/channels/"+channel).object().optJSONArray("latestVideos");
                    return r==null?new JSONArray():r;
                }));
                weights.add(4.0);
            }
            for(int k=0;k<jobs.size();k++){
                JSONArray list;
                try{list=jobs.get(k).get(40,java.util.concurrent.TimeUnit.SECONDS);}
                catch(InterruptedException e){Thread.currentThread().interrupt();throw e;}
                catch(Exception e){last=e;continue;}
                boolean fromChannel=k>=channelJobs;
                int limit=fromChannel?8:40;
                for(int p=0;p<Math.min(limit,list.length());p++){
                    JSONObject v=list.optJSONObject(p);
                    String id=v==null?"":Ui.id(v);
                    if(id.isEmpty() || watched.contains(id))continue;
                    if(v.optBoolean("isShort",false))continue;
                    int len=v.optInt("lengthSeconds",0);
                    if(len>0 && len<60)continue;
                    double add=weights.get(k)*(1.0-p/(double)(limit+5));
                    score.put(id,score.getOrDefault(id,0.0)+add);
                    if(!videos.containsKey(id))videos.put(id,v);
                }
            }
        }finally{pool.shutdownNow();}
        java.util.Random random=new java.util.Random();
        for(String id:videos.keySet()){
            String author=videos.get(id).optString("authorId","");
            double s=score.get(id);
            s+=Math.min(4,likes.getOrDefault(author,0)*0.8);
            if(subIds.contains(author))s+=2;
            score.put(id,s*(0.85+random.nextDouble()*0.3));
        }
        List<String> order=new ArrayList<>(videos.keySet());
        order.sort((a,b)->Double.compare(score.get(b),score.get(a)));
        // No more than two in a row from the same channel near the top.
        JSONArray out=new JSONArray();
        List<String> later=new ArrayList<>();
        HashMap<String,Integer> perAuthor=new HashMap<>();
        for(String id:order){
            JSONObject v=videos.get(id);
            String author=v.optString("authorId",v.optString("author",""));
            int n=perAuthor.getOrDefault(author,0);
            if(n>=2 && out.length()<40){later.add(id);continue;}
            perAuthor.put(author,n+1);
            out.put(v);
        }
        for(String id:later)out.put(videos.get(id));
        if(out.length()<10){
            try{
                JSONArray trending=Api.get(this,"/api/v1/trending?region=EC").array();
                for(int i=0;i<trending.length();i++){
                    JSONObject v=trending.optJSONObject(i);
                    if(v!=null && !videos.containsKey(Ui.id(v)) && !watched.contains(Ui.id(v)))out.put(v);
                }
            }catch(Exception e){last=e;}
        }
        if(out.length()==0 && last!=null)throw last;
        return out;
    }

    private void importHelp(){
        new AlertDialog.Builder(this).setTitle("Importar suscripciones")
            .setMessage("Trae los canales que sigues en YouTube sin iniciar sesión:\n\n"+
                "1. En el navegador entra a takeout.google.com con tu cuenta.\n"+
                "2. Pulsa «Anular selección» y marca solo «YouTube y YouTube Music».\n"+
                "3. En «Todos los datos de YouTube incluidos» deja solo «suscripciones».\n"+
                "4. Crea la exportación y descarga el archivo .zip que te llega.\n"+
                "5. Vuelve aquí, toca «Elegir archivo» y selecciona ese .zip "+
                "(o el subscriptions.csv que trae dentro).\n\n"+
                "También sirve la exportación de suscripciones de NewPipe (.json). "+
                "Cada persona puede importar las suyas en su propio teléfono.")
            .setPositiveButton("Elegir archivo",(d,w)->pickSubscriptions())
            .setNegativeButton("Cancelar",null).show();
    }

    private void pickSubscriptions(){
        Intent pick=new Intent(Intent.ACTION_OPEN_DOCUMENT);
        pick.addCategory(Intent.CATEGORY_OPENABLE);
        pick.setType("*/*");
        try{startActivityForResult(pick,PICK_SUBSCRIPTIONS);}
        catch(Exception e){
            Toast.makeText(this,"Este equipo no tiene un selector de archivos. "+
                "Importa desde el teléfono.",Toast.LENGTH_LONG).show();
        }
    }

    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request!=PICK_SUBSCRIPTIONS || result!=RESULT_OK || data==null || data.getData()==null)return;
        Uri file=data.getData();
        Toast.makeText(this,"Leyendo suscripciones…",Toast.LENGTH_SHORT).show();
        executor.execute(()->{
            String message;
            try{
                java.util.Map<String,String> channels=Importer.read(this,file);
                int added=Store.addSubscriptions(this,channels);
                int already=channels.size()-added;
                message=added==0?"Ya seguías los "+channels.size()+" canales de ese archivo."
                    :"Se importaron "+added+" canales"+(already>0?" ("+already+" ya los seguías)":"")+
                    ".\n\nSus videos salen en «Seguidos», sus Shorts en «Shorts» y "+
                    "también ayudan a «Para ti».";
            }catch(Exception e){
                message="No se pudo importar.\n"+e.getMessage();
            }
            final String text=message;
            runOnUiThread(()->{
                if(isFinishing() || isDestroyed())return;
                new AlertDialog.Builder(this).setTitle("Importar suscripciones")
                    .setMessage(text).setPositiveButton("Listo",null).show();
                refresh(true);
            });
        });
    }

    private static final String SHORTS_QUERY="#shorts en español";
    /** Popular Spanish-speaking channels used when there are few subscriptions. */
    private static final String[] SHORTS_SEEDS={
        "@luisitocomunica","@JuegaGerman","@elrubiusOMG","@Mikecrack","@TheGrefg",
        "@Fernanfloo","@AuronPlay","@ibai","@LaCobraaa","@KarinaYJeimy"};

    /**
     * Shorts feed. YouTube's search hides Shorts in shelves that the extractor skips,
     * so the real Shorts come from the "Shorts" tab of followed channels (plus popular
     * ones), interleaved; a search fills in if that brings too little.
     */
    private JSONArray shortsFeed() throws Exception{
        List<String> channels=new ArrayList<>();
        JSONArray subs=Store.subscriptions(this);
        List<String> mine=new ArrayList<>();
        for(int i=0;i<subs.length();i++){
            JSONObject sub=subs.optJSONObject(i);
            String id=sub==null?"":sub.optString("id","");
            if(id.matches("UC[A-Za-z0-9_-]{22}"))mine.add(id);
        }
        java.util.Collections.shuffle(mine);
        for(String id:mine)if(channels.size()<10)channels.add(id);
        if(Api.useDirect(this)){
            List<String> seeds=new ArrayList<>(java.util.Arrays.asList(SHORTS_SEEDS));
            java.util.Collections.shuffle(seeds);
            for(String seed:seeds)if(channels.size()<12)channels.add(seed);
        }
        JSONArray out=new JSONArray();
        Exception last=null;
        ExecutorService pool=Executors.newFixedThreadPool(4);
        try{
            List<Future<JSONArray>> jobs=new ArrayList<>();
            for(String channel:channels)jobs.add(pool.submit(()->{
                JSONArray items=Api.get(this,"/api/v1/channels/"+channel+"/shorts")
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
                    JSONArray found=Api.get(this,"/api/v1/search?q="+Api.encode(SHORTS_QUERY)+"&type=video").array();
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

    /** Fetches up to 20 channels in parallel and interleaves their latest videos. */
    private JSONArray followed() throws Exception{
        JSONArray subs=Store.subscriptions(this),out=new JSONArray();
        ExecutorService pool=Executors.newFixedThreadPool(4);
        List<Future<JSONArray>> jobs=new ArrayList<>();
        try{
            for(int i=0;i<subs.length() && jobs.size()<20;i++){
                JSONObject sub=subs.optJSONObject(i);
                if(sub==null)continue;
                String channel=sub.optString("id","");
                if(!channel.matches("UC[A-Za-z0-9_-]{22}"))continue;
                jobs.add(pool.submit(()->{
                    JSONArray items=Api.get(this,"/api/v1/channels/"+channel)
                        .object().optJSONArray("latestVideos");
                    return items==null?new JSONArray():items;
                }));
            }
            List<JSONArray> lists=new ArrayList<>();
            for(Future<JSONArray> job:jobs){
                try{lists.add(job.get());}
                catch(InterruptedException e){Thread.currentThread().interrupt();throw e;}
                catch(Exception ignored){/* one unavailable channel must not block all */}
            }
            for(int j=0;j<10;j++)for(JSONArray items:lists){
                JSONObject v=items.optJSONObject(j);
                if(v!=null)out.put(v);
            }
        }finally{pool.shutdownNow();}
        return out;
    }

    /** Row of followed channels; each one opens its channel page. */
    private void addChannelStrip(){
        JSONArray subs=Store.subscriptions(this);
        if(subs.length()==0)return;
        HorizontalScrollView strip=new HorizontalScrollView(this);
        strip.setHorizontalScrollBarEnabled(false);
        LinearLayout list=Ui.horizontal(this);
        list.setGravity(Gravity.TOP);
        list.setPadding(Ui.dp(this,8),0,Ui.dp(this,8),Ui.dp(this,10));
        strip.addView(list);
        for(int i=0;i<subs.length();i++){
            JSONObject sub=subs.optJSONObject(i);
            if(sub==null)continue;
            JSONObject face=new JSONObject();
            try{
                face.put("authorId",sub.optString("id",""));
                face.put("author",sub.optString("name","Canal"));
                face.put("authorThumbnail",sub.optString("thumbnail",""));
            }catch(Exception ignored){}
            LinearLayout item=Ui.vertical(this);
            item.setGravity(Gravity.CENTER_HORIZONTAL);
            item.addView(Cards.avatar(this,face),Ui.lp(this,56,56));
            TextView name=Ui.text(this,sub.optString("name","Canal"),11,Ui.WHITE,false);
            name.setSingleLine(true);
            name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            name.setGravity(Gravity.CENTER);
            name.setPadding(0,Ui.dp(this,5),0,0);
            item.addView(name,Ui.lp(this,68,-2));
            item.setOnClickListener(v->ChannelActivity.open(this,face));
            LinearLayout.LayoutParams p=Ui.lp(this,72,-2);
            p.leftMargin=Ui.dp(this,2);
            list.addView(item,p);
        }
        feed.addView(strip);
        feed.addView(Ui.divider(this),Ui.lp(this,-1,1));
    }

    private void libraryPicker(){
        String[] names={"Continuar viendo","Favoritos","Ver después","Historial"};
        for(String name:names){
            TextView chip=Ui.pill(this,name,name.equals(librarySection));
            LinearLayout.LayoutParams p=Ui.lp(this,-2,38);
            p.rightMargin=Ui.dp(this,8);
            libraryTabs.addView(chip,p);
            chip.setOnClickListener(v->{
                librarySection=name;libraryTabs.removeAllViews();libraryPicker();library();
            });
        }
    }

    private void library(){
        ++token;
        progress.setVisibility(View.GONE);
        if("Continuar viendo".equals(librarySection)) {
            cards(Store.continueWatching(this));
            return;
        }
        String key="Favoritos".equals(librarySection)?"favorites":
            ("Ver después".equals(librarySection)?"watch_later":"history");
        cards(Store.list(this,key));
        if("Historial".equals(librarySection) && Store.list(this,"history").length()>0){
            TextView clear=Ui.pill(this,"Borrar historial",false);
            LinearLayout.LayoutParams p=Ui.lp(this,-1,44);
            p.setMargins(Ui.dp(this,15),Ui.dp(this,12),Ui.dp(this,15),Ui.dp(this,12));
            feed.addView(clear,p);
            clear.setOnClickListener(v->new AlertDialog.Builder(this)
                .setMessage("¿Eliminar el historial de reproducción local?")
                .setPositiveButton("Eliminar",(d,w)->{Store.clearHistory(this);library();})
                .setNegativeButton("Cancelar",null).show());
        }
    }

    private void downloads(){
        ++token;
        progress.setVisibility(View.GONE);
        feed.removeAllViews();
        JSONArray items=Downloads.entries(this);
        if(items.length()==0){
            empty("Aquí aparecerán tus videos descargados.\nAbre un video y pulsa ↓ Descargar.");
            return;
        }
        for(int i=items.length()-1;i>=0;i--){
            JSONObject item=items.optJSONObject(i);
            if(item==null)continue;
            long downloadId=item.optLong("downloadId",-1);
            int state=Downloads.status(this,downloadId);
            String label=Downloads.description(state);
            addCard(item,0,label,()->{
                if(state==DownloadManager.STATUS_SUCCESSFUL){
                    Uri uri=Downloads.uri(this,downloadId);
                    if(uri!=null)play(item,uri.toString());
                    else Toast.makeText(this,"El archivo no está disponible",Toast.LENGTH_LONG).show();
                } else Toast.makeText(this,label,Toast.LENGTH_LONG).show();
            },()->new AlertDialog.Builder(this)
                .setTitle("Eliminar descarga")
                .setMessage("¿Borrar el archivo descargado del teléfono?")
                .setPositiveButton("Eliminar",(d,w)->{Downloads.remove(this,downloadId);downloads();})
                .setNegativeButton("Cancelar",null).show());
        }
    }

    private void cards(JSONArray items){
        feed.removeAllViews();
        shownIds.clear();
        shortsRow=null;
        shortsCount=0;
        if("Inicio".equals(tab))addContinueSection();
        if("Seguidos".equals(tab))addChannelStrip();
        if(items==null || items.length()==0){
            if(feed.getChildCount()==0)
                empty("No hay videos aquí por ahora.\nPrueba otra búsqueda.");
            return;
        }
        if(pagedPath!=null)scroll.post(this::fillScreen);
        if("Shorts".equals(tab)){shortsGrid(items);return;}
        HashMap<String,Long> resume=resumeMap();
        for(int i=0;i<Math.min(90,items.length());i++){
            JSONObject item=items.optJSONObject(i);
            if(item==null || Ui.id(item).isEmpty())continue;
            shownIds.add(Ui.id(item));
            long at=item.optLong("resumeMs",0);
            if(at<=0 && resume.containsKey(Ui.id(item)))at=resume.get(Ui.id(item));
            addCard(item,at,"",()->play(item,null),null);
        }
        if(feed.getChildCount()==0)empty("No encontramos videos para mostrar.");
    }

    private HashMap<String,Long> resumeMap(){
        HashMap<String,Long> map=new HashMap<>();
        JSONArray saved=Store.continueWatching(this);
        for(int i=0;i<saved.length();i++){
            JSONObject o=saved.optJSONObject(i);
            if(o!=null)map.put(o.optString("videoId",""),o.optLong("resumeMs",0));
        }
        return map;
    }

    /** Two-column grid of vertical tiles. Prefers real Shorts (≤ 3 min) when there are enough. */
    private void shortsGrid(JSONArray items){
        List<JSONObject> picked=new ArrayList<>(), all=new ArrayList<>();
        for(int i=0;i<items.length();i++){
            JSONObject o=items.optJSONObject(i);
            if(o==null || Ui.id(o).isEmpty() || Ui.live(o))continue;
            all.add(o);
            int len=o.optInt("lengthSeconds",0);
            if(o.optBoolean("isShort",false) || (len>0 && len<=180))picked.add(o);
        }
        if(picked.size()<4)picked=all;
        for(JSONObject item:picked)addShortTile(item);
        if(feed.getChildCount()==0)empty("No encontramos Shorts para mostrar.");
    }

    private void addShortTile(JSONObject item){
        if(!shownIds.add(Ui.id(item)))return;
        int width=getResources().getDisplayMetrics().widthPixels;
        int gap=Ui.dp(this,4);
        int cols=Ui.isTv(this)?6:2;
        int tileW=(width-gap*(cols+1))/cols;
        if(shortsRow==null || shortsCount%cols==0){
            shortsRow=Ui.horizontal(this);
            shortsRow.setPadding(gap,0,gap,gap);
            feed.addView(shortsRow);
        }
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(tileW,tileW*16/9);
        if(shortsCount%cols!=0)p.leftMargin=gap;
        shortsRow.addView(Cards.shortTile(this,item,()->play(item,null)),p);
        shortsCount++;
    }

    /** Keeps loading while the list is still too short to scroll (e.g. on a wide TV). */
    private void fillScreen(){
        View child=scroll.getChildAt(0);
        if(child!=null && child.getHeight()<scroll.getHeight()+Ui.dp(this,900))loadMorePage();
    }

    /** Appends the next page of results when the user nears the end of the list. */
    private void loadMorePage(){
        if(pagedPath==null || pageLoading || pageEnd || progress.getVisibility()==View.VISIBLE)return;
        pageLoading=true;
        final int current=token, page=nextPage;
        final String path=pagedPath+"&page="+page;
        progress.setVisibility(View.VISIBLE);
        executor.execute(()->{
            JSONArray more;
            try{more=Api.get(this,path).array();}catch(Exception e){more=null;}
            final JSONArray found=more;
            runOnUiThread(()->{
                if(current!=token || isFinishing() || isDestroyed())return;
                progress.setVisibility(View.GONE);
                pageLoading=false;
                if(found==null)return; // network hiccup: the next scroll retries
                nextPage=page+1;
                int added=0;
                HashMap<String,Long> resume=resumeMap();
                for(int i=0;i<found.length();i++){
                    JSONObject item=found.optJSONObject(i);
                    if(item==null || Ui.id(item).isEmpty() || shownIds.contains(Ui.id(item)))continue;
                    if(minLength>0 && item.optInt("lengthSeconds",0)<minLength)continue;
                    if("Shorts".equals(tab)){
                        int len=item.optInt("lengthSeconds",0);
                        if(Ui.live(item) || len>180)continue;
                        addShortTile(item);
                    }else{
                        shownIds.add(Ui.id(item));
                        Long at=resume.get(Ui.id(item));
                        addCard(item,at==null?0:at,"",()->play(item,null),null);
                    }
                    added++;
                }
                if(found.length()==0 || (added==0 && page>(minLength>0?12:6)))pageEnd=true;
                else scroll.post(this::fillScreen);
            });
        });
    }

    private void addContinueSection() {
        JSONArray items=Store.continueWatching(this);
        if(items.length()==0) return;
        LinearLayout headingRow=Ui.horizontal(this);
        headingRow.setPadding(Ui.dp(this,14),Ui.dp(this,10),Ui.dp(this,14),Ui.dp(this,10));
        TextView title=Ui.text(this,"Continuar viendo",18,Ui.WHITE,true);
        headingRow.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        TextView all=Ui.pill(this,"Ver todos",false);
        all.setTextSize(13);
        all.setOnClickListener(v->{
            librarySection="Continuar viendo";
            changeTab("Biblioteca");
        });
        headingRow.addView(all);
        feed.addView(headingRow);

        HorizontalScrollView strip=new HorizontalScrollView(this);
        strip.setHorizontalScrollBarEnabled(false);
        LinearLayout list=Ui.horizontal(this);
        list.setGravity(Gravity.TOP);
        list.setPadding(Ui.dp(this,10),0,Ui.dp(this,10),0);
        strip.addView(list);
        for(int i=0;i<Math.min(items.length(),12);i++) {
            JSONObject item=items.optJSONObject(i);
            if(item==null || Ui.id(item).isEmpty())continue;
            LinearLayout card=Ui.vertical(this);
            LinearLayout.LayoutParams cardParams=Ui.lp(this,176,-2);
            cardParams.leftMargin=Ui.dp(this,4);
            cardParams.rightMargin=Ui.dp(this,4);
            list.addView(card,cardParams);
            card.addView(Cards.thumbnail(this,item,item.optLong("resumeMs",0),8),Ui.lp(this,-1,99));
            TextView name=Ui.text(this,item.optString("title","Video"),13,Ui.WHITE,true);
            name.setMaxLines(2);
            name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            name.setPadding(0,Ui.dp(this,7),0,Ui.dp(this,3));
            card.addView(name);
            String time=Ui.duration((int)(item.optLong("resumeMs",0)/1000));
            TextView resume=Ui.text(this,item.optString("author","")+" · desde "+time,11,Ui.MUTED,false);
            resume.setSingleLine(true);
            resume.setEllipsize(android.text.TextUtils.TruncateAt.END);
            card.addView(resume);
            card.setOnClickListener(v->play(item,null));
            card.setOnLongClickListener(v->{videoMenu(item,()->play(item,null));return true;});
        }
        feed.addView(strip);
        View spacing=Ui.divider(this);
        LinearLayout.LayoutParams sp=Ui.lp(this,-1,4);
        sp.topMargin=Ui.dp(this,16);
        sp.bottomMargin=Ui.dp(this,4);
        feed.addView(spacing,sp);
    }

    private void addCard(JSONObject video,long resumeMs,String suffix,Runnable action,Runnable longPress){
        View card=Cards.video(this,video,resumeMs,suffix,action,
            ()->videoMenu(video,action),longPress);
        int cols=Ui.columns(this);
        if(cols<=1){feed.addView(card,Ui.lp(this,-1,-2));return;}
        // TV: rows of several cards, like the YouTube app on a television.
        View last=feed.getChildCount()==0?null:feed.getChildAt(feed.getChildCount()-1);
        LinearLayout row;
        if(last instanceof LinearLayout && "grid".equals(last.getTag())
                && ((LinearLayout)last).getChildCount()<cols){
            row=(LinearLayout)last;
        }else{
            row=Ui.horizontal(this);
            row.setTag("grid");
            row.setGravity(Gravity.TOP);
            row.setPadding(Ui.dp(this,6),Ui.dp(this,6),Ui.dp(this,6),0);
            row.setWeightSum(cols);
            feed.addView(row,Ui.lp(this,-1,-2));
        }
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-2,1);
        p.setMargins(Ui.dp(this,6),0,Ui.dp(this,6),0);
        row.addView(card,p);
    }

    private void videoMenu(JSONObject video,Runnable open){
        String vid=Ui.id(video);
        boolean fav=Store.favorite(this,vid), later=Store.inWatchLater(this,vid);
        boolean resumable=Store.progressMs(this,vid)>0;
        List<String> labels=new ArrayList<>();
        List<Runnable> actions=new ArrayList<>();
        labels.add("▶ Abrir video");actions.add(open);
        labels.add(fav?"★ Quitar de Favoritos":"☆ Guardar en Favoritos");
        actions.add(()->{
            boolean added=Store.toggleFavorite(this,video);
            toast(added?"Agregado a Favoritos":"Quitado de Favoritos");
            if("Biblioteca".equals(tab))library();
        });
        labels.add(later?"✓ Quitar de Ver después":"◷ Ver después");
        actions.add(()->{
            boolean added=Store.toggleWatchLater(this,video);
            toast(added?"Agregado a Ver después":"Quitado de Ver después");
            if("Biblioteca".equals(tab))library();
        });
        if(resumable){
            labels.add("✕ Quitar de Continuar viendo");
            actions.add(()->{
                Store.clearProgress(this,vid);
                toast("Quitado de Continuar viendo");
                if("Biblioteca".equals(tab))library();
                else if("Inicio".equals(tab))refresh(false);
            });
        }
        if(video.optString("authorId","").startsWith("UC") || !video.optString("authorHandle","").isEmpty()){
            labels.add("◉ Ir al canal");
            actions.add(()->ChannelActivity.open(this,video));
        }
        if(PlaybackService.nowPlayingJson!=null){
            labels.add("≡ Reproducir a continuación");
            actions.add(()->{
                PlaybackService.addUpNext(video);
                toast("Se reproducirá cuando termine el video actual");
            });
        }
        labels.add("↗ Compartir");
        actions.add(()->{
            Intent send=new Intent(Intent.ACTION_SEND);
            send.setType("text/plain");
            send.putExtra(Intent.EXTRA_TEXT,"https://www.youtube.com/watch?v="+vid);
            startActivity(Intent.createChooser(send,"Compartir video"));
        });
        new AlertDialog.Builder(this)
            .setTitle(video.optString("title","Video"))
            .setItems(labels.toArray(new String[0]),(d,choice)->actions.get(choice).run())
            .show();
    }

    private void toast(String message){
        Toast.makeText(this,message,Toast.LENGTH_SHORT).show();
    }

    private void play(JSONObject video,String offline){
        Intent intent=new Intent(this,PlayerActivity.class);
        intent.putExtra("video",video.toString());
        if(offline!=null)intent.putExtra("offlineUri",offline);
        startActivity(intent);
    }

    private void empty(String message){
        feed.removeAllViews();
        // Unavailable search/trending servers must not hide locally saved progress.
        if("Inicio".equals(tab))addContinueSection();
        TextView view=Ui.text(this,message,15,Ui.MUTED,false);
        view.setGravity(Gravity.CENTER);
        view.setLineSpacing(Ui.dp(this,3),1f);
        view.setPadding(Ui.dp(this,22),Ui.dp(this,60),Ui.dp(this,22),Ui.dp(this,18));
        feed.addView(view,Ui.lp(this,-1,-2));
    }

    private void settings(){
        String[] actions={
            "Fuente de videos: "+(Api.useDirect(this)?"Directa (NewPipe)":"Invidious"),
            "Ventana flotante automática: "+(
                getSharedPreferences(Api.PREFS,0).getBoolean("auto_pip",true)?"Activada":"Desactivada"),
            "Información de versión y funciones",
            "Privacidad y limitaciones",
            "Tema: "+themeLabel(Ui.themeMode(this)),
            "Saltar patrocinios (SponsorBlock): "+(Prefs.sponsorBlock(this)?"Activado":"Desactivado"),
            "Reproducción automática: "+(Prefs.autoplay(this)?"Activada":"Desactivada"),
            "⟳ Buscar actualizaciones (versión "+Ui.version(this)+")",
            "⇩ Importar suscripciones de YouTube"
        };
        new AlertDialog.Builder(this).setTitle("Configuración")
            .setItems(actions,(d,which)->{
                if(which==0)serverPicker();
                else if(which==1){
                    boolean prior=getSharedPreferences(Api.PREFS,0).getBoolean("auto_pip",true);
                    getSharedPreferences(Api.PREFS,0).edit().putBoolean("auto_pip",!prior).apply();
                    settings();
                } else if(which==2)showVersionInfo();
                else if(which==3)privacy();
                else if(which==4)themePicker();
                else if(which==5){Prefs.toggleSponsorBlock(this);settings();}
                else if(which==6){Prefs.toggleAutoplay(this);settings();}
                else if(which==7)Updater.check(this,true);
                else importHelp();
            }).setNegativeButton("Cerrar",null).show();
    }

    private static String themeLabel(String mode){
        return "dark".equals(mode)?"Oscuro":("light".equals(mode)?"Claro":"Según el sistema");
    }

    private void themePicker(){
        String[] modes={"system","light","dark"};
        String[] labels={"Según el sistema","Claro","Oscuro"};
        int current=java.util.Arrays.asList(modes).indexOf(Ui.themeMode(this));
        new AlertDialog.Builder(this).setTitle("Tema")
            .setSingleChoiceItems(labels,Math.max(0,current),(d,which)->{
                d.dismiss();
                if(!modes[which].equals(Ui.themeMode(this))){
                    Ui.setThemeMode(this,modes[which]);
                    recreate();
                }
            }).setNegativeButton("Cancelar",null).show();
    }

    private void showVersionInfo() {
        new AlertDialog.Builder(this)
            .setTitle("YungaTube · versión "+Ui.version(this))
            .setMessage("Edición instalada: "+getPackageName()+
                "\n\nPara encontrar los controles de reproducción, abre un video "+
                "y toca «☾ Funciones» en la barra superior. Allí están "+
                "Temporizador, calidad, velocidad, ventana flotante, solo "+
                "audio, descargas, Ver después y favoritos.\n\n"+
                "Si la app muestra otro número de versión, estás abriendo "+
                "una instalación anterior.")
            .setPositiveButton("Entendido",null).show();
    }

    private void serverPicker(){
        String[] options={
            "Directa · NewPipe (recomendada)",
            "Nadeko","NerdVPN","ChocolateMoo","Tiekoetter",
            "Servidor HTTPS propio..."
        };
        new AlertDialog.Builder(this).setTitle("Fuente para obtener videos")
            .setMessage("La fuente directa consulta YouTube sin iniciar sesión. "+
                "Las instancias de Invidious son servicios de terceros y pueden fallar.")
            .setItems(options,(d,index)->{
                if(index==0){Api.selectDirect(this);refresh(true);}
                else if(index<=Api.INSTANCES.length){
                    Api.setInstance(this,Api.INSTANCES[index-1]);
                    refresh(true);
                }else customServer();
            }).setNegativeButton("Cancelar",null).show();
    }

    private void customServer(){
        EditText input=new EditText(this);
        input.setSingleLine();
        input.setText(Api.configured(this));
        new AlertDialog.Builder(this).setTitle("Servidor Invidious HTTPS")
            .setView(input)
            .setPositiveButton("Aplicar",(d,w)->{
                String entered=Api.validate(input.getText().toString());
                if(entered==null)
                    Toast.makeText(this,"Introduce un dominio HTTPS válido",Toast.LENGTH_LONG).show();
                else{Api.setInstance(this,entered);refresh(true);}
            }).setNegativeButton("Cancelar",null).show();
    }

    private void privacy(){
        new AlertDialog.Builder(this).setTitle("Sobre YungaTube")
            .setMessage("YungaTube es una aplicación independiente y no está afiliada "+
                "a YouTube. No solicita una cuenta de Google. Los favoritos, "+
                "el historial y las listas se guardan localmente. "+
                "El modo directo consulta servidores de YouTube; las instancias "+
                "Invidious son servicios de terceros. "+
                "La reproducción y las descargas dependen de los formatos "+
                "disponibles y pueden dejar de funcionar. No incluye YouTube "+
                "Music Premium, beneficios de membresía ni contenido protegido.")
            .setPositiveButton("Entendido",null).show();
    }

    @Override protected void onStart(){
        super.onStart();
        mini.onStart();
    }
    @Override protected void onStop(){
        mini.onStop();
        super.onStop();
    }
    @Override protected void onPause(){
        mini.onPause();
        super.onPause();
    }
    @Override protected void onResume(){
        super.onResume();
        mini.onResume();
        Updater.resumePending(this);
        // Re-render with fresh local progress; the network feed comes from cache
        // so the list (and scroll position) is kept after closing a video.
        // The first resume follows onCreate, which already started loading.
        if(!resumedOnce){resumedOnce=true;return;}
        if(root!=null && ("Biblioteca".equals(tab)||"Descargas".equals(tab)||"Inicio".equals(tab))){
            int y=scroll.getScrollY();
            refresh(false);
            scroll.post(()->scroll.scrollTo(0,y));
        }
    }
    @Override public void onBackPressed(){
        if(searchBox.getVisibility()==View.VISIBLE){toggleSearch(false);return;}
        // Back from search results or another tab returns home instead of closing.
        if(!"Inicio".equals(tab)){changeTab("Inicio");return;}
        super.onBackPressed();
    }
    @Override protected void onDestroy(){
        ++token;
        executor.shutdownNow();
        super.onDestroy();
    }
}
