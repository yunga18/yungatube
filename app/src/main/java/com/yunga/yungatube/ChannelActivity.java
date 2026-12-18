package com.yunga.yungatube;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * A channel page (header + Videos / Shorts / En vivo / Listas tabs) or, with the
 * "playlist" extra, a playlist page. Both load more items when scrolled to the end.
 */
public final class ChannelActivity extends Activity {
    private static final String[][] TABS={
        {"videos","Videos"},{"shorts","Shorts"},{"streams","En vivo"},{"playlists","Listas"}};

    /** Opens the channel of a video, if it has a usable channel id or @handle. */
    static void open(Activity from,JSONObject video){
        String id=video.optString("authorId","");
        if(!id.matches("UC[A-Za-z0-9_-]{22}"))id=video.optString("authorHandle","");
        if(id.isEmpty()){
            Toast.makeText(from,"No encontramos el canal de este video",Toast.LENGTH_SHORT).show();
            return;
        }
        Intent intent=new Intent(from,ChannelActivity.class);
        intent.putExtra("channel",id);
        intent.putExtra("name",video.optString("author",""));
        from.startActivity(intent);
    }

    static void openPlaylist(Activity from,String playlistId,String title){
        Intent intent=new Intent(from,ChannelActivity.class);
        intent.putExtra("playlist",playlistId);
        intent.putExtra("name",title);
        from.startActivity(intent);
    }

    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private String channel, playlist, tab="videos", continuation="";
    private JSONObject info=new JSONObject();
    private final JSONArray loaded=new JSONArray();
    private LinearLayout header, tabRow, list, gridRow;
    private TextView footer, titleBar;
    private ScrollView scroll;
    private boolean loading=false;
    private int token=0, gridCount=0;
    private MiniPlayer mini;

    @Override public void onCreate(Bundle state){
        Ui.theme(this);
        super.onCreate(state);
        channel=getIntent().getStringExtra("channel");
        playlist=getIntent().getStringExtra("playlist");
        if((channel==null || channel.isEmpty()) && (playlist==null || playlist.isEmpty())){
            finish();return;
        }
        Ui.lightBars(this);
        Ui.remoteFocus(this);
        build();
        if(playlist!=null)loadPlaylist(false);
        else loadChannel();
    }

    private void build(){
        LinearLayout root=Ui.vertical(this);
        root.setBackgroundColor(Ui.BG);
        mini=new MiniPlayer(this,root,0);
        setContentView(mini.view());
        Ui.insets(this,root);

        LinearLayout bar=Ui.horizontal(this);
        bar.setPadding(Ui.dp(this,4),Ui.dp(this,4),Ui.dp(this,12),Ui.dp(this,4));
        TextView back=Ui.icon(this,"‹","Volver");
        back.setTextSize(30);
        back.setOnClickListener(v->finish());
        bar.addView(back,Ui.lp(this,44,44));
        titleBar=Ui.text(this,getIntent().getStringExtra("name")==null?"":
            getIntent().getStringExtra("name"),18,Ui.WHITE,true);
        titleBar.setSingleLine(true);
        titleBar.setEllipsize(TextUtils.TruncateAt.END);
        bar.addView(titleBar,new LinearLayout.LayoutParams(0,-2,1));
        root.addView(bar);

        scroll=new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout content=Ui.vertical(this);
        header=Ui.vertical(this);
        content.addView(header);
        HorizontalScrollView tabsScroll=new HorizontalScrollView(this);
        tabsScroll.setHorizontalScrollBarEnabled(false);
        tabRow=Ui.horizontal(this);
        tabRow.setPadding(Ui.dp(this,8),0,Ui.dp(this,8),0);
        tabsScroll.addView(tabRow);
        content.addView(tabsScroll);
        content.addView(Ui.divider(this),Ui.lp(this,-1,1));
        list=Ui.vertical(this);
        list.setPadding(0,Ui.dp(this,8),0,0);
        content.addView(list);
        footer=Ui.text(this,"Cargando...",13,Ui.MUTED,false);
        footer.setGravity(Gravity.CENTER);
        footer.setPadding(0,Ui.dp(this,18),0,Ui.dp(this,28));
        content.addView(footer,Ui.lp(this,-1,-2));
        scroll.addView(content);
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        // Load the next page when the user gets close to the end.
        scroll.setOnScrollChangeListener((v,x,y,ox,oy)->{
            View child=scroll.getChildAt(0);
            if(child!=null && y+scroll.getHeight()>=child.getHeight()-Ui.dp(this,600))loadMore();
        });
    }

    // ------------------------------------------------------------------ channel

    private void loadChannel(){
        String path="/api/v1/channels/"+channel;
        worker.execute(()->{
            try{
                JSONObject data=Api.get(this,path).object();
                runOnUiThread(()->{
                    if(isFinishing() || isDestroyed())return;
                    info=data;
                    if(channel.startsWith("@") && data.optString("authorId","").startsWith("UC"))
                        channel=data.optString("authorId");
                    channelHeader();
                    tabs();
                    // The direct source already sends the first page of videos.
                    JSONArray first=data.optJSONArray("videos");
                    if(first!=null && first.length()>0){
                        continuation=data.optString("continuation","");
                        show(first);
                    }else{
                        JSONArray available=data.optJSONArray("tabs");
                        String start="videos";
                        if(available!=null && available.length()>0 && !contains(available,"videos"))
                            for(String[] t:TABS)if(contains(available,t[0])){start=t[0];break;}
                        selectTab(start);
                    }
                });
            }catch(Exception e){
                runOnUiThread(()->footer.setText("No se pudo abrir el canal.\n"+e.getMessage()));
            }
        });
    }

    private void channelHeader(){
        header.removeAllViews();
        String name=info.optString("author",getIntent().getStringExtra("name"));
        titleBar.setText(name);
        String banner=info.optString("banner","");
        if(banner.isEmpty())banner=lastUrl(info.optJSONArray("authorBanners"));
        if(banner.startsWith("https://")){
            ImageView image=new ImageView(this);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            image.setBackgroundColor(Ui.SOFT);
            Images.loadUrl(image,banner);
            FrameLayout frame=new FrameLayout(this);
            frame.addView(image,new FrameLayout.LayoutParams(-1,-1));
            Cards.round(frame,12,this);
            int width=getResources().getDisplayMetrics().widthPixels-Ui.dp(this,24);
            LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,width*10/62);
            p.setMargins(Ui.dp(this,12),Ui.dp(this,4),Ui.dp(this,12),0);
            header.addView(frame,p);
        }
        LinearLayout row=Ui.horizontal(this);
        row.setPadding(Ui.dp(this,14),Ui.dp(this,14),Ui.dp(this,14),Ui.dp(this,6));
        JSONObject avatarSource=new JSONObject();
        try{
            avatarSource.put("author",name);
            String thumb=info.optString("authorThumbnail","");
            if(thumb.isEmpty())thumb=lastUrl(info.optJSONArray("authorThumbnails"));
            avatarSource.put("authorThumbnail",thumb);
        }catch(Exception ignored){}
        row.addView(Cards.avatar(this,avatarSource),Ui.lp(this,72,72));
        LinearLayout texts=Ui.vertical(this);
        texts.setPadding(Ui.dp(this,14),0,0,0);
        TextView title=Ui.text(this,name,22,Ui.WHITE,true);
        title.setMaxLines(2);
        texts.addView(title);
        long subs=info.optLong("subCount",-1);
        String handle=getIntent().getStringExtra("channel");
        String meta=(handle!=null && handle.startsWith("@")?handle+" · ":"")
            +(subs>=0?Ui.count(subs)+" suscriptores":"");
        if(!meta.isEmpty()){
            TextView m=Ui.text(this,meta,13,Ui.MUTED,false);
            m.setPadding(0,Ui.dp(this,6),0,0);
            texts.addView(m);
        }
        row.addView(texts,new LinearLayout.LayoutParams(0,-2,1));
        header.addView(row);
        String about=info.optString("description","").trim();
        if(!about.isEmpty()){
            TextView description=Ui.text(this,about,13,Ui.MUTED,false);
            description.setMaxLines(2);
            description.setEllipsize(TextUtils.TruncateAt.END);
            description.setLineSpacing(Ui.dp(this,2),1f);
            description.setPadding(Ui.dp(this,14),Ui.dp(this,4),Ui.dp(this,14),0);
            description.setOnClickListener(v->{
                boolean open=description.getMaxLines()>2;
                description.setMaxLines(open?2:Integer.MAX_VALUE);
            });
            header.addView(description);
        }
        TextView subscribe=Ui.action(this,"");
        subscribe.setTextSize(14);
        styleSubscribe(subscribe);
        subscribe.setOnClickListener(v->{
            String id=info.optString("authorId",channel);
            if(!id.matches("UC[A-Za-z0-9_-]{22}")){toast("No se pudo identificar el canal");return;}
            boolean now=Store.toggleSubscription(this,id,name,avatarSource.optString("authorThumbnail",""));
            toast(now?"Suscrito a "+name:"Ya no sigues este canal");
            styleSubscribe(subscribe);
        });
        LinearLayout.LayoutParams sp=Ui.lp(this,-1,40);
        sp.setMargins(Ui.dp(this,14),Ui.dp(this,14),Ui.dp(this,14),Ui.dp(this,10));
        header.addView(subscribe,sp);
    }

    private void styleSubscribe(TextView button){
        boolean subscribed=Store.subscribed(this,info.optString("authorId",channel));
        button.setText(subscribed?"Suscrito":"Suscribirse");
        button.setTextColor(subscribed?Ui.WHITE:Ui.ON);
        button.setBackground(Ui.background(subscribed?Ui.PANEL:Ui.WHITE,20,this));
    }

    private void tabs(){
        tabRow.removeAllViews();
        JSONArray available=info.optJSONArray("tabs");
        for(String[] t:TABS){
            if(available!=null && available.length()>0 && !contains(available,t[0]))continue;
            boolean active=t[0].equals(tab);
            LinearLayout item=Ui.vertical(this);
            item.setGravity(Gravity.CENTER_HORIZONTAL);
            TextView label=Ui.text(this,t[1],15,active?Ui.WHITE:Ui.MUTED,true);
            label.setGravity(Gravity.CENTER);
            label.setPadding(Ui.dp(this,14),Ui.dp(this,12),Ui.dp(this,14),Ui.dp(this,10));
            item.addView(label);
            View underline=new View(this);
            underline.setBackgroundColor(active?Ui.WHITE:Color.TRANSPARENT);
            item.addView(underline,Ui.lp(this,-1,2));
            item.setOnClickListener(v->selectTab(t[0]));
            tabRow.addView(item);
        }
    }

    private static boolean contains(JSONArray array,String value){
        for(int i=0;i<array.length();i++)if(value.equals(array.optString(i)))return true;
        return false;
    }

    private void selectTab(String next){
        tab=next;
        tabs();
        clear();
        continuation="";
        fetch(false);
    }

    private void clear(){
        token++;
        loading=false;
        list.removeAllViews();
        while(loaded.length()>0)loaded.remove(0);
        gridRow=null;
        gridCount=0;
        footer.setText("Cargando...");
    }

    /** Loads the current tab (or the next page of it). */
    private void fetch(boolean more){
        if(loading)return;
        loading=true;
        final int current=token;
        String path=playlist!=null
            ? "/api/v1/playlists/"+playlist
            : "/api/v1/channels/"+channel+"/"+tab;
        if(more)path+="?continuation="+Api.encode(continuation);
        final String request=path;
        footer.setText("Cargando...");
        worker.execute(()->{
            try{
                JSONObject data=Api.get(this,request).object();
                runOnUiThread(()->{
                    if(current!=token || isFinishing() || isDestroyed())return;
                    loading=false;
                    continuation=data.optString("continuation","");
                    if(playlist!=null && !more)playlistHeader(data);
                    JSONArray items="playlists".equals(tab) && playlist==null
                        ? data.optJSONArray("playlists") : data.optJSONArray("videos");
                    show(items==null?new JSONArray():items);
                });
            }catch(Exception e){
                runOnUiThread(()->{
                    if(current!=token)return;
                    loading=false;
                    footer.setText("No se pudo cargar.\n"+e.getMessage());
                });
            }
        });
    }

    private void loadMore(){
        if(!loading && !continuation.isEmpty())fetch(true);
    }

    private void show(JSONArray items){
        String channelName=info.optString("author","");
        for(int i=0;i<items.length();i++){
            JSONObject item=items.optJSONObject(i);
            if(item==null)continue;
            if(playlist==null && "playlists".equals(tab)){
                addPlaylistRow(item);
                continue;
            }
            if(Ui.id(item).isEmpty())continue;
            try{
                if(item.optString("author","").isEmpty() && !channelName.isEmpty())
                    item.put("author",channelName);
                if(item.optString("authorId","").isEmpty() && channel!=null && channel.startsWith("UC"))
                    item.put("authorId",channel);
            }catch(Exception ignored){}
            loaded.put(item);
            final int index=loaded.length()-1;
            if(playlist==null && "shorts".equals(tab))addShort(item);
            else list.addView(Cards.compact(this,item,()->play(index),()->menu(item)));
        }
        boolean empty=list.getChildCount()==0;
        footer.setText(empty?"No hay contenido en esta sección."
            :(continuation.isEmpty()?"":"Cargando más..."));
        if(!continuation.isEmpty())scroll.post(()->{
            View child=scroll.getChildAt(0);
            if(child!=null && child.getHeight()<=scroll.getHeight()+Ui.dp(this,600))loadMore();
        });
    }

    private void menu(JSONObject item){
        boolean later=Store.inWatchLater(this,Ui.id(item));
        java.util.List<String> labels=new ArrayList<>();
        labels.add(later?"✓ Quitar de Ver después":"◷ Ver después");
        if(PlaybackService.nowPlayingJson!=null)labels.add("≡ Reproducir a continuación");
        new android.app.AlertDialog.Builder(this).setTitle(item.optString("title","Video"))
            .setItems(labels.toArray(new String[0]),(d,which)->{
                if(which==0){
                    boolean added=Store.toggleWatchLater(this,item);
                    toast(added?"Agregado a Ver después":"Quitado de Ver después");
                }else{
                    PlaybackService.addUpNext(item);
                    toast("Se reproducirá cuando termine el video actual");
                }
            }).show();
    }

    private void addShort(JSONObject item){
        int width=getResources().getDisplayMetrics().widthPixels;
        int gap=Ui.dp(this,3);
        int tileW=(width-gap*4)/3;
        if(gridRow==null || gridCount%3==0){
            gridRow=Ui.horizontal(this);
            gridRow.setPadding(gap,0,gap,gap);
            list.addView(gridRow);
        }
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(tileW,tileW*16/9);
        if(gridCount%3!=0)p.leftMargin=gap;
        final int index=loaded.length()-1;
        gridRow.addView(Cards.shortTile(this,item,()->ShortsActivity.open(this,loaded,index,false)),p);
        gridCount++;
    }

    private void addPlaylistRow(JSONObject item){
        String id=item.optString("playlistId","");
        if(id.isEmpty())return;
        LinearLayout row=Ui.horizontal(this);
        row.setGravity(Gravity.TOP);
        row.setPadding(Ui.dp(this,12),Ui.dp(this,6),Ui.dp(this,12),Ui.dp(this,6));
        FrameLayout thumb=new FrameLayout(this);
        ImageView image=new ImageView(this);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        image.setBackgroundColor(Ui.SOFT);
        thumb.addView(image,new FrameLayout.LayoutParams(-1,-1));
        String url=item.optString("playlistThumbnail","");
        if(url.startsWith("//"))url="https:"+url;
        Images.loadUrl(image,url);
        long count=item.optLong("videoCount",-1);
        TextView badge=Ui.text(this,"☰ "+(count>=0?count+" videos":"Lista"),11,Color.WHITE,true);
        badge.setPadding(Ui.dp(this,5),Ui.dp(this,2),Ui.dp(this,5),Ui.dp(this,2));
        badge.setBackground(Ui.background(0xCC000000,4,this));
        FrameLayout.LayoutParams bp=new FrameLayout.LayoutParams(-2,-2,Gravity.RIGHT|Gravity.BOTTOM);
        bp.setMargins(0,0,Ui.dp(this,6),Ui.dp(this,6));
        thumb.addView(badge,bp);
        Cards.round(thumb,8,this);
        row.addView(thumb,Ui.lp(this,168,94));
        LinearLayout texts=Ui.vertical(this);
        texts.setPadding(Ui.dp(this,10),Ui.dp(this,2),0,0);
        TextView title=Ui.text(this,item.optString("title","Lista"),14,Ui.WHITE,true);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(title);
        TextView author=Ui.text(this,item.optString("author",info.optString("author","")),12,Ui.MUTED,false);
        author.setPadding(0,Ui.dp(this,4),0,0);
        texts.addView(author);
        row.addView(texts,new LinearLayout.LayoutParams(0,-2,1));
        row.setOnClickListener(v->openPlaylist(this,id,item.optString("title","Lista")));
        list.addView(row);
    }

    // ----------------------------------------------------------------- playlist

    private void loadPlaylist(boolean more){
        tabRow.setVisibility(View.GONE);
        fetch(more);
    }

    private void playlistHeader(JSONObject data){
        header.removeAllViews();
        String title=data.optString("title",getIntent().getStringExtra("name"));
        titleBar.setText(title);
        info=data;
        LinearLayout box=Ui.vertical(this);
        box.setPadding(Ui.dp(this,14),Ui.dp(this,6),Ui.dp(this,14),Ui.dp(this,12));
        TextView name=Ui.text(this,title,22,Ui.WHITE,true);
        box.addView(name);
        long count=data.optLong("videoCount",-1);
        String meta=data.optString("author","")+(count>=0?" · "+count+" videos":"");
        TextView m=Ui.text(this,meta,13,Ui.MUTED,false);
        m.setPadding(0,Ui.dp(this,6),0,Ui.dp(this,12));
        box.addView(m);
        TextView playAll=Ui.action(this,"▶  Reproducir todo");
        playAll.setTextColor(Ui.ON);
        playAll.setBackground(Ui.background(Ui.WHITE,20,this));
        playAll.setOnClickListener(v->play(0));
        box.addView(playAll,Ui.lp(this,-1,40));
        header.addView(box);
    }

    /** Opens a video; inside a playlist the following videos play automatically. */
    private void play(int index){
        if(index<0 || index>=loaded.length())return;
        Intent intent=new Intent(this,PlayerActivity.class);
        intent.putExtra("video",loaded.optJSONObject(index).toString());
        if(playlist!=null){
            JSONArray queue=new JSONArray();
            ArrayList<JSONObject> copy=new ArrayList<>();
            for(int i=0;i<loaded.length();i++)copy.add(loaded.optJSONObject(i));
            for(JSONObject o:copy)queue.put(Store.small(o));
            intent.putExtra("queue",queue.toString());
            intent.putExtra("queueIndex",index);
        }
        startActivity(intent);
    }

    private static String lastUrl(JSONArray images){
        if(images==null || images.length()==0)return "";
        JSONObject last=images.optJSONObject(images.length()-1);
        String url=last==null?"":last.optString("url","");
        return url.startsWith("//")?"https:"+url:url;
    }

    private void toast(String message){
        Toast.makeText(this,message,Toast.LENGTH_SHORT).show();
    }

    @Override protected void onStart(){ super.onStart(); if(mini!=null)mini.onStart(); }
    @Override protected void onResume(){ super.onResume(); if(mini!=null)mini.onResume(); }
    @Override protected void onPause(){ if(mini!=null)mini.onPause(); super.onPause(); }
    @Override protected void onStop(){ if(mini!=null)mini.onStop(); super.onStop(); }

    @Override protected void onDestroy(){
        worker.shutdownNow();
        super.onDestroy();
    }
}
