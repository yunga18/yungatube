package com.yunga.yungatube;

import android.net.Uri;
import org.json.JSONArray;
import org.json.JSONObject;
import org.schabi.newpipe.extractor.NewPipe;
import org.schabi.newpipe.extractor.StreamingService;
import org.schabi.newpipe.extractor.Image;
import org.schabi.newpipe.extractor.InfoItem;
import org.schabi.newpipe.extractor.ListExtractor;
import org.schabi.newpipe.extractor.Page;
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabs;
import org.schabi.newpipe.extractor.playlist.PlaylistInfo;
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem;
import org.schabi.newpipe.extractor.services.youtube.ItagItem;
import org.schabi.newpipe.extractor.services.youtube.dashmanifestcreators.YoutubeProgressiveDashManifestCreator;
import org.schabi.newpipe.extractor.stream.AudioTrackType;
import org.schabi.newpipe.extractor.stream.DeliveryMethod;
import org.schabi.newpipe.extractor.stream.StreamType;
import org.schabi.newpipe.extractor.localization.Localization;
import org.schabi.newpipe.extractor.localization.ContentCountry;
import org.schabi.newpipe.extractor.kiosk.KioskExtractor;
import org.schabi.newpipe.extractor.search.SearchExtractor;
import org.schabi.newpipe.extractor.stream.StreamInfo;
import org.schabi.newpipe.extractor.stream.StreamInfoItem;
import org.schabi.newpipe.extractor.stream.SubtitlesStream;
import org.schabi.newpipe.extractor.stream.VideoStream;
import org.schabi.newpipe.extractor.stream.AudioStream;
import org.schabi.newpipe.extractor.channel.ChannelInfo;
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabInfo;
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandler;
import java.util.List;
import java.util.ArrayList;

final class DirectExtractor {
    private static volatile boolean initialized=false;
    private DirectExtractor() {}
    private static synchronized void setup() {
        if(initialized) return;
        // "es-419" (Latin American Spanish) is a language YouTube supports; "es-EC" is
        // not, and YouTube then answered with English titles.
        NewPipe.init(new DirectDownloader(),new Localization("es","419"),new ContentCountry("EC"));
        initialized=true;
    }
    static Api.Result get(String path) throws Exception {
        setup();
        Uri uri=Uri.parse("https://yungatube.local"+path);
        List<String> segments=uri.getPathSegments();
        if(segments.size()<3 || !"api".equals(segments.get(0)) || !"v1".equals(segments.get(1)))
            throw new IllegalArgumentException("Ruta no soportada");
        StreamingService service=NewPipe.getService("YouTube");
        String command=segments.get(2);
        switch(command) {
            case "trending": {
                KioskExtractor<StreamInfoItem> kiosk=service.getKioskList().getDefaultKioskExtractor();
                kiosk.fetchPage();
                return new Api.Result("direct",items(kiosk.getInitialPage().getItems()).toString());
            }
            case "search": {
                String q=uri.getQueryParameter("q");
                if(q==null || q.trim().isEmpty()) throw new Exception("Búsqueda vacía");
                int page=1;
                try { page=Math.max(1,Integer.parseInt(uri.getQueryParameter("page"))); }
                catch(Exception ignored) {}
                return new Api.Result("direct",searchPage(service,q,page).toString());
            }
            case "videos": {
                if(segments.size()!=4 || !segments.get(3).matches("[A-Za-z0-9_-]{11}"))
                    throw new Exception("ID de video inválido");
                String id=segments.get(3);
                StreamInfo video=StreamInfo.getInfo(service,"https://www.youtube.com/watch?v="+id);
                JSONObject data=videoJson(video);
                return new Api.Result("direct",data.toString());
            }
            case "channels": {
                if(segments.size()<4) throw new Exception("ID de canal inválido");
                String key=channelKey(segments.get(3));
                if(segments.size()==4) return new Api.Result("direct",channelJson(service,key).toString());
                String tab=tabFilter(segments.get(4));
                return new Api.Result("direct",
                    channelTab(service,key,tab,uri.getQueryParameter("continuation")).toString());
            }
            case "playlists": {
                if(segments.size()!=4 || !segments.get(3).matches("[A-Za-z0-9_-]{10,64}"))
                    throw new Exception("ID de lista inválido");
                return new Api.Result("direct",
                    playlistJson(service,segments.get(3),uri.getQueryParameter("continuation")).toString());
            }
            default: throw new Exception("Ruta desconocida");
        }
    }
    /**
     * Search results page by page (?page=2, 3…), like Invidious, so the list can keep
     * loading while scrolling. The extractor and its next page are kept per query.
     */
    private static JSONArray searchPage(StreamingService service,String q,int page) throws Exception {
        Object[] saved=page>1?PAGES.get("search|"+q+"|"+page):null;
        if(saved==null) {
            SearchExtractor search=service.getSearchExtractor(q);
            search.fetchPage();
            ListExtractor.InfoItemsPage<InfoItem> current=search.getInitialPage();
            // Rebuild the chain when the saved one was evicted or the app restarted.
            for(int n=2;n<=page;n++) {
                if(current.getNextPage()==null || !Page.isValid(current.getNextPage())) return new JSONArray();
                current=search.getPage(current.getNextPage());
            }
            keepSearch(q,page+1,search,current.getNextPage());
            return items(current.getItems());
        }
        SearchExtractor search=(SearchExtractor)saved[0];
        ListExtractor.InfoItemsPage<InfoItem> current=search.getPage((Page)saved[1]);
        keepSearch(q,page+1,search,current.getNextPage());
        return items(current.getItems());
    }

    private static void keepSearch(String q,int page,SearchExtractor search,Page next) {
        if(next!=null && Page.isValid(next)) PAGES.put("search|"+q+"|"+page,new Object[]{search,next});
    }

    // ------------------------------------------------------------ channels & playlists

    /** Continuation tokens handed to the UI, mapped to the extractor pages they stand for. */
    private static final java.util.Map<String,Object[]> PAGES=java.util.Collections.synchronizedMap(
        new java.util.LinkedHashMap<String,Object[]>(64,0.75f,true){
            @Override protected boolean removeEldestEntry(java.util.Map.Entry<String,Object[]> e){
                return size()>300;
            }
        });
    private static final java.util.concurrent.atomic.AtomicLong NEXT_TOKEN=
        new java.util.concurrent.atomic.AtomicLong(1);

    private static String remember(Object handler,Page page) {
        if(page==null || !Page.isValid(page)) return "";
        String token="p"+NEXT_TOKEN.getAndIncrement();
        PAGES.put(token,new Object[]{handler,page});
        return token;
    }

    /** "UC…" or "@handle" → NewPipe channel id ("channel/UC…" or "@handle"). */
    private static String channelKey(String raw) throws Exception {
        if(raw.matches("UC[A-Za-z0-9_-]{22}")) return "channel/"+raw;
        if(raw.matches("@[\\p{L}\\p{N}._-]{2,100}")) return raw;
        throw new Exception("ID de canal inválido");
    }

    /** UI tab names (Invidious style) → NewPipe content filters. */
    private static String tabFilter(String name) throws Exception {
        switch(name) {
            case "videos": return ChannelTabs.VIDEOS;
            case "shorts": return ChannelTabs.SHORTS;
            case "streams": return ChannelTabs.LIVESTREAMS;
            case "playlists": return ChannelTabs.PLAYLISTS;
            default: throw new Exception("Sección de canal desconocida");
        }
    }

    private static String tabName(String filter) {
        if(ChannelTabs.VIDEOS.equals(filter)) return "videos";
        if(ChannelTabs.SHORTS.equals(filter)) return "shorts";
        if(ChannelTabs.LIVESTREAMS.equals(filter)) return "streams";
        if(ChannelTabs.PLAYLISTS.equals(filter)) return "playlists";
        return "";
    }

    private static JSONObject channelJson(StreamingService service,String key) throws Exception {
        ChannelInfo channel=ChannelInfo.getInfo(service,"https://www.youtube.com/"+key);
        JSONObject result=new JSONObject();
        String id=channelId(channel.getUrl());
        if(id.isEmpty() && channel.getFeedUrl()!=null) {
            String fromFeed=Uri.parse(channel.getFeedUrl()).getQueryParameter("channel_id");
            if(fromFeed!=null && fromFeed.matches("UC[A-Za-z0-9_-]{22}")) id=fromFeed;
        }
        if(id.isEmpty() && key.startsWith("channel/")) id=key.substring(8);
        result.put("authorId",id);
        result.put("author",channel.getName());
        if(channel.getSubscriberCount()>=0) result.put("subCount",channel.getSubscriberCount());
        if(channel.getDescription()!=null) result.put("description",channel.getDescription());
        String avatar=bestImage(channel.getAvatars(),176);
        if(!avatar.isEmpty()) result.put("authorThumbnail",avatar);
        String banner=bestImage(channel.getBanners(),300);
        if(!banner.isEmpty()) result.put("banner",banner);
        JSONArray tabs=new JSONArray();
        JSONArray videos=new JSONArray();
        String continuation="";
        for(ListLinkHandler tab:channel.getTabs()) {
            String filter=tab.getContentFilters().isEmpty()?"":tab.getContentFilters().get(0);
            String name=tabName(filter);
            if(name.isEmpty()) continue;
            tabs.put(name);
            if(ChannelTabs.VIDEOS.equals(filter) && videos.length()==0) {
                try {
                    ChannelTabInfo info=ChannelTabInfo.getInfo(service,tab);
                    videos=items(info.getRelatedItems());
                    continuation=remember(tab,info.getNextPage());
                } catch(Exception ignored) { /* the header still works without videos */ }
            }
        }
        result.put("tabs",tabs);
        result.put("latestVideos",videos);
        result.put("videos",videos);
        result.put("continuation",continuation);
        return result;
    }

    private static JSONObject channelTab(StreamingService service,String key,String filter,
                                         String continuation) throws Exception {
        List<? extends InfoItem> found;
        Object handler;
        Page next;
        Object[] saved=continuation==null?null:PAGES.get(continuation);
        if(saved!=null) {
            handler=saved[0];
            ListExtractor.InfoItemsPage<InfoItem> page=
                ChannelTabInfo.getMoreItems(service,(ListLinkHandler)handler,(Page)saved[1]);
            found=page.getItems();
            next=page.getNextPage();
        } else {
            ListLinkHandler tab=service.getChannelTabLHFactory()
                .fromQuery(key,java.util.Collections.singletonList(filter),"");
            ChannelTabInfo info=ChannelTabInfo.getInfo(service,tab);
            handler=tab;
            found=info.getRelatedItems();
            next=info.getNextPage();
        }
        JSONObject result=new JSONObject();
        if(ChannelTabs.PLAYLISTS.equals(filter)) result.put("playlists",playlists(found));
        else result.put("videos",items(found));
        result.put("continuation",remember(handler,next));
        return result;
    }

    private static JSONObject playlistJson(StreamingService service,String id,String continuation)
            throws Exception {
        String url="https://www.youtube.com/playlist?list="+id;
        JSONObject result=new JSONObject();
        Object[] saved=continuation==null?null:PAGES.get(continuation);
        if(saved!=null) {
            ListExtractor.InfoItemsPage<StreamInfoItem> page=
                PlaylistInfo.getMoreItems(service,url,(Page)saved[1]);
            result.put("videos",items(page.getItems()));
            result.put("continuation",remember(url,page.getNextPage()));
            return result;
        }
        PlaylistInfo info=PlaylistInfo.getInfo(service,url);
        result.put("playlistId",id);
        result.put("title",info.getName());
        result.put("author",info.getUploaderName()==null?"":info.getUploaderName());
        result.put("authorId",channelId(info.getUploaderUrl()));
        if(info.getStreamCount()>=0) result.put("videoCount",info.getStreamCount());
        result.put("videos",items(info.getRelatedItems()));
        result.put("continuation",remember(url,info.getNextPage()));
        return result;
    }

    private static JSONArray playlists(List<? extends InfoItem> things) {
        JSONArray result=new JSONArray();
        if(things==null) return result;
        for(InfoItem one:things) {
            if(!(one instanceof PlaylistInfoItem)) continue;
            PlaylistInfoItem item=(PlaylistInfoItem)one;
            String list=Uri.parse(item.getUrl()).getQueryParameter("list");
            if(list==null || !list.matches("[A-Za-z0-9_-]{10,64}")) continue;
            JSONObject out=new JSONObject();
            try {
                out.put("playlistId",list);
                out.put("title",item.getName());
                out.put("author",item.getUploaderName()==null?"":item.getUploaderName());
                if(item.getStreamCount()>=0) out.put("videoCount",item.getStreamCount());
                String thumb=bestImage(item.getThumbnails(),180);
                if(!thumb.isEmpty()) out.put("playlistThumbnail",thumb);
                result.put(out);
            } catch(Exception ignored) {}
        }
        return result;
    }

    private static JSONArray items(List<? extends InfoItem> things) {
        JSONArray result=new JSONArray();
        if(things==null) return result;
        for(InfoItem one:things) {
            if(!(one instanceof StreamInfoItem)) continue;
            StreamInfoItem item=(StreamInfoItem)one;
            String id=id(item.getUrl());
            if(id.isEmpty()) continue;
            JSONObject out=new JSONObject();
            try {
                out.put("videoId",id);
                out.put("title",item.getName());
                out.put("author",item.getUploaderName());
                out.put("authorId",channelId(item.getUploaderUrl()));
                String handle=handle(item.getUploaderUrl());
                if(!handle.isEmpty()) out.put("authorHandle",handle);
                out.put("lengthSeconds",Math.max(0,item.getDuration()));
                out.put("publishedText",item.getTextualUploadDate());
                if(item.getViewCount()>=0) out.put("viewCount",item.getViewCount());
                String avatar=bestImage(item.getUploaderAvatars(),88);
                if(!avatar.isEmpty()) out.put("authorThumbnail",avatar);
                StreamType type=item.getStreamType();
                if(type==StreamType.LIVE_STREAM || type==StreamType.AUDIO_LIVE_STREAM)
                    out.put("liveNow",true);
                if(item.isShortFormContent()) out.put("isShort",true);
                result.put(out);
            } catch(Exception ignored) {}
        }
        return result;
    }
    /** Smallest image at least {@code minPx} tall (or the largest available). */
    private static String bestImage(List<Image> images,int minPx) {
        if(images==null || images.isEmpty()) return "";
        Image best=null;
        for(Image image:images) {
            if(image.getUrl()==null || !image.getUrl().startsWith("https://")) continue;
            if(best==null) {best=image;continue;}
            int h=image.getHeight(), b=best.getHeight();
            boolean bigEnough=h>=minPx, bestBigEnough=b>=minPx;
            if(bigEnough && (!bestBigEnough || h<b)) best=image;
            else if(!bigEnough && !bestBigEnough && h>b) best=image;
        }
        return best==null?"":best.getUrl();
    }
    private static String id(String address) {
        if(address==null) return "";
        Uri uri=Uri.parse(address);
        String id=uri.getQueryParameter("v");
        if(id==null && "youtu.be".equalsIgnoreCase(uri.getHost())) id=uri.getLastPathSegment();
        if(id==null && uri.getLastPathSegment()!=null
            && uri.getLastPathSegment().matches("[A-Za-z0-9_-]{11}"))
            id=uri.getLastPathSegment();
        return id!=null && id.matches("[A-Za-z0-9_-]{11}")? id:"";
    }
    private static String handle(String url) {
        if(url==null) return "";
        String last=Uri.parse(url).getLastPathSegment();
        return last!=null && last.startsWith("@") ? last : "";
    }
    private static String channelId(String url) {
        if(url==null) return "";
        String last=Uri.parse(url).getLastPathSegment();
        return last!=null && last.matches("UC[A-Za-z0-9_-]{22}") ? last : "";
    }
    /** DASH manifest for a progressive stream so ExoPlayer requests bounded byte ranges. */
    private static String manifest(String url,ItagItem itag,long durationSeconds) {
        if(itag==null) return "";
        try {
            return YoutubeProgressiveDashManifestCreator.fromProgressiveStreamingUrl(
                url,itag,durationSeconds);
        } catch(Exception e) { return ""; }
    }
    private static JSONObject videoJson(StreamInfo info) throws Exception {
        JSONObject out=new JSONObject();
        out.put("videoId",id(info.getUrl()));
        out.put("title",info.getName());
        out.put("author",info.getUploaderName());
        out.put("authorId",channelId(info.getUploaderUrl()));
        long duration=Math.max(0,info.getDuration());
        out.put("lengthSeconds",duration);
        if(info.getViewCount()>=0) out.put("viewCount",info.getViewCount());
        if(info.getLikeCount()>=0) out.put("likeCount",info.getLikeCount());
        if(info.getUploaderSubscriberCount()>=0)
            out.put("subCount",info.getUploaderSubscriberCount());
        String published=info.getTextualUploadDate();
        if(published!=null) out.put("publishedText",published);
        String avatar=bestImage(info.getUploaderAvatars(),88);
        if(!avatar.isEmpty()) out.put("authorThumbnail",avatar);
        if(info.getDescription()!=null && info.getDescription().content()!=null)
            out.put("description",plain(info.getDescription().content()));
        StreamType type=info.getStreamType();
        boolean live=type==StreamType.LIVE_STREAM || type==StreamType.AUDIO_LIVE_STREAM;
        out.put("liveNow",live);
        out.put("recommendedVideos",items(info.getRelatedItems()));
        // Subtitles as WebVTT, which the player renders directly.
        JSONArray captions=new JSONArray();
        if(info.getSubtitles()!=null) for(SubtitlesStream sub:info.getSubtitles()) {
            if(!sub.isUrl() || sub.getContent()==null) continue;
            String url=sub.getContent().replaceAll("&fmt=[^&]*","")+"&fmt=vtt";
            if(!url.startsWith("https://")) continue;
            JSONObject c=new JSONObject();
            String name=sub.getDisplayLanguageName();
            c.put("label",(name==null||name.isEmpty()?sub.getLanguageTag():name)
                +(sub.isAutoGenerated()?" (automáticos)":""));
            c.put("languageCode",sub.getLanguageTag());
            c.put("auto",sub.isAutoGenerated());
            c.put("url",url);
            c.put("translatable",true);
            captions.put(c);
        }
        out.put("captions",captions);

        // Muxed (audio+video) progressive MP4, usually only 360p.
        JSONArray streams=new JSONArray();
        if(!live && info.getVideoStreams()!=null) {
            for(VideoStream stream:info.getVideoStreams()) {
                if(stream.isVideoOnly() || !stream.isUrl()
                    || stream.getDeliveryMethod()!=DeliveryMethod.PROGRESSIVE_HTTP) continue;
                String content=stream.getContent();
                if(content==null || !content.startsWith("https://")) continue;
                String format=stream.getFormat()==null ? "" : stream.getFormat().getSuffix();
                if(!"mp4".equalsIgnoreCase(format)) continue;
                JSONObject s=new JSONObject();
                s.put("itag",Integer.toString(stream.getItag()));
                s.put("type","video/mp4");
                s.put("url",content);
                s.put("resolution",stream.getResolution());
                streams.put(s);
            }
        }
        out.put("formatStreams",streams);

        // Video-only tracks. Only H.264 (avc1): AV1/VP9 often have no hardware
        // decoder, which made ExoPlayer silently drop the picture and play audio only.
        JSONArray videoOnly=new JSONArray();
        if(!live && info.getVideoOnlyStreams()!=null) {
            for(VideoStream stream:info.getVideoOnlyStreams()) {
                if(!stream.isUrl() || stream.getDeliveryMethod()!=DeliveryMethod.PROGRESSIVE_HTTP)
                    continue;
                String url=stream.getContent();
                String codec=stream.getCodec()==null?"":stream.getCodec();
                if(url==null || !url.startsWith("https://") || !codec.startsWith("avc1")) continue;
                int height=stream.getHeight()>0?stream.getHeight():parseHeight(stream.getResolution());
                if(height<=0 || height>1080) continue;
                JSONObject s=new JSONObject();
                s.put("itag",stream.getItag());
                s.put("url",url);
                s.put("height",height);
                s.put("fps",stream.getFps());
                s.put("resolution",stream.getResolution());
                s.put("type","video/mp4");
                s.put("manifest",manifest(url,stream.getItagItem(),duration));
                videoOnly.put(s);
            }
        }
        out.put("videoOnlyStreams",videoOnly);

        // Best AAC track in the original language (not dubbed/descriptive).
        JSONArray audioStreams=new JSONArray();
        AudioStream bestAudio=null, anyAudio=null;
        if(!live && info.getAudioStreams()!=null) {
            for(AudioStream stream:info.getAudioStreams()) {
                if(!stream.isUrl() || stream.getDeliveryMethod()!=DeliveryMethod.PROGRESSIVE_HTTP)
                    continue;
                String url=stream.getContent();
                if(url==null || !url.startsWith("https://")) continue;
                String ext=stream.getFormat()==null?"":stream.getFormat().getSuffix();
                if(!"m4a".equalsIgnoreCase(ext)) continue;
                if(anyAudio==null || stream.getAverageBitrate()>anyAudio.getAverageBitrate())
                    anyAudio=stream;
                AudioTrackType track=stream.getAudioTrackType();
                if(track!=null && track!=AudioTrackType.ORIGINAL) continue;
                if(bestAudio==null || stream.getAverageBitrate()>bestAudio.getAverageBitrate())
                    bestAudio=stream;
            }
        }
        if(bestAudio==null) bestAudio=anyAudio;
        if(bestAudio!=null) {
            JSONObject s=new JSONObject();
            s.put("url",bestAudio.getContent());
            s.put("type","audio/mp4");
            s.put("bitrate",bestAudio.getAverageBitrate());
            s.put("manifest",manifest(bestAudio.getContent(),bestAudio.getItagItem(),duration));
            audioStreams.put(s);
        }
        out.put("audioStreams",audioStreams);

        String hls=info.getHlsUrl();
        out.put("hlsUrl",hls==null?"":hls);
        return out;
    }
    private static int parseHeight(String resolution) {
        if(resolution==null) return 0;
        java.util.regex.Matcher m=java.util.regex.Pattern.compile("(\\d{3,4})p").matcher(resolution);
        return m.find()?Integer.parseInt(m.group(1)):0;
    }
    private static String plain(String html) {
        if(html.indexOf('<')<0) return html;
        return android.text.Html.fromHtml(html.replace("\n","<br>"),
            android.text.Html.FROM_HTML_MODE_LEGACY).toString();
    }
}
