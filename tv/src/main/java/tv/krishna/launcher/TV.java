package tv.krishna.launcher;
import android.app.*;import android.os.Bundle;import android.view.*;import android.webkit.*;import android.net.Uri;
import androidx.media3.common.*;import androidx.media3.exoplayer.ExoPlayer;import androidx.media3.ui.PlayerView;
import androidx.media3.datasource.DefaultHttpDataSource;import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import org.json.*;import org.jsoup.*;import org.jsoup.nodes.*;
import java.net.*;import java.util.*;import java.util.concurrent.*;

public class TV extends Activity {
 static final String SITE="https://bhoomtv.org", UA="Mozilla/5.0 (Linux; Android 11) AppleWebKit/537.36 Chrome/126.0 Mobile Safari/537.36";
 android.widget.FrameLayout frame;WebView home;PlayerView screen;ExoPlayer player;int generation;
 ExecutorService pool=Executors.newFixedThreadPool(5);
 Set<String> started=ConcurrentHashMap.newKeySet();
 Map<String,JSONObject> records=new ConcurrentHashMap<>();
 JSONArray seed;
 WebView embedded;
 int mirrorIndex;
 boolean nativeFrame;
 static final String MEDIA_EVENTS =
    "(()=>{"
    +" const failure='krishnatv:media-failed';"
    +" let failedVideo=null;"
    +" const seen=new WeakSet();"
    +" document.addEventListener('playing',event=>{"
    +"   const video=event.target;"
    +"   if(!(video instanceof HTMLVideoElement))return;"
    +"   failedVideo=null;"
    +"   if(seen.has(video))return;"
    +"   seen.add(video); video.defaultMuted=false; video.muted=false;"
    +"   if(video.volume===0) video.volume=1;"
    +" },true);"
    +" document.addEventListener('error',event=>{if(event.target instanceof HTMLVideoElement && event.target.error)failedVideo=event.target;},true);"
    +" function report(){if(window===top)console.info('KT_MEDIA_FAILED');else parent.postMessage(failure,'*');}"
    +" function visible(el){const r=el.getBoundingClientRect();return r.width>0&&r.height>0&&getComputedStyle(el).visibility!=='hidden';}"
    +" window.addEventListener('message',event=>{"
    +"   if(event.data!==failure)return;"
    +"   if(window===top){if(window.ktSurface && window.ktSurface.contentWindow===event.source)report();return;}"
    +"   const nested=Array.from(document.querySelectorAll('iframe')).filter(visible).sort((a,b)=>b.clientWidth*b.clientHeight-a.clientWidth*a.clientHeight);"
    +"   if(nested.length && event.source===nested[0].contentWindow)report();"
    +" });"
    +" setInterval(()=>{"
    +"   const failed=failedVideo&&failedVideo.isConnected&&failedVideo.error;"
    +"   if(window===top){if(failed&&window.ktSurface===failedVideo)report();return;}"
    +"   if(failed || (document.body && /stream is down or unreachable|error.{0,15}102630/i.test(document.body.innerText)))report();"
    +" },1200);"
    +"})()";
 void watchStartup(JSONObject channel,int token){
    screen.postDelayed(()->{
        if(token!=generation || isDestroyed() || nativeFrame || screen==null) return;
        if(channel.optString("page").startsWith(SITE+"/live/")) failed(channel);
    },4000);
 }
 public void onCreate(Bundle state){super.onCreate(state);
 try(Scanner s=new Scanner(getAssets().open("channels.json"),"UTF-8")){seed=new JSONArray(s.useDelimiter("\\A").next());}catch(Exception e){seed=new JSONArray();}
 frame=new android.widget.FrameLayout(this);setContentView(frame);home=new WebView(this);frame.addView(home);home.setBackgroundColor(0xff161032);home.getSettings().setJavaScriptEnabled(true);home.getSettings().setAllowContentAccess(false);home.setWebViewClient(new WebViewClient(){public boolean shouldOverrideUrlLoading(WebView w,String url){return true;}});home.addJavascriptInterface(this,"TV");home.loadUrl("file:///android_asset/home.html");}
 void js(String code){runOnUiThread(()->{if(!isDestroyed())home.evaluateJavascript(code,null);});}
 String key(String s){return s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]","");}
 @JavascriptInterface public String channels(){
   JSONArray list=new JSONArray();
   for(int i=0;i<seed.length();i++){
     JSONObject item=seed.optJSONObject(i);if(item==null || "unavailable".equals(item.optString("source")) || (item.optString("page").isEmpty() && item.optString("url").isEmpty()))continue;
     String id=Integer.toString(i);records.put(id,item);
     try{JSONObject tile=new JSONObject();tile.put("id",id);tile.put("title",item.getString("title"));tile.put("language",item.getString("language"));tile.put("logo",item.optString("logo"));tile.put("available",!item.optString("source").equals("unavailable"));list.put(tile);}catch(JSONException ignored){}
   }
   return list.toString();
 }
 @JavascriptInterface public void search(String previous){runOnUiThread(()->{
   android.widget.EditText input=new android.widget.EditText(this);input.setSingleLine(true);input.setText(previous);input.setSelection(input.length());input.setHint("Channel name");
   AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Search all channels").setView(input).setPositiveButton("Search",(d,i)->js("searchFor("+JSONObject.quote(input.getText().toString())+")")).setNegativeButton("Cancel",null).create();
   input.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
   input.setOnEditorActionListener((v,action,event)->{if(action!=android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH)return false;js("searchFor("+JSONObject.quote(input.getText().toString())+")");dialog.dismiss();return true;});
   dialog.setOnShowListener(d->{input.requestFocus();input.post(()->((android.view.inputmethod.InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).showSoftInput(input,android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT));});dialog.show();
 });}
 Document get(String url)throws Exception{return Jsoup.connect(url).userAgent(UA).timeout(7000).get();}
 boolean media(String u){return u.startsWith("https://")&&Uri.decode(u).toLowerCase(Locale.ROOT).matches(".*\\.(mpd|m3u8)([?#&].*)?$");}
 String resolve(JSONObject o)throws Exception{String direct=o.optString("url");if(media(direct))return direct;String page=o.getString("page");Document d=get(page);
 for(Element opt:d.select("li[data-post][data-nume]")){if(!o.optString("num").isEmpty()&&!opt.attr("data-nume").equals(o.optString("num")))continue;
 try{String body=Jsoup.connect(SITE+"/wp-admin/admin-ajax.php").userAgent(UA).referrer(page).timeout(6000).ignoreContentType(true).data("action","doo_player_ajax","post",opt.attr("data-post"),"type",opt.attr("data-type"),"nume",opt.attr("data-nume")).post().text();String u=new JSONObject(body).optString("embed_url");if(u.startsWith("<")){Element el=Jsoup.parse(u,page).selectFirst("iframe[src],video[src],source[src]");if(el!=null)u=el.absUrl("src");}if(media(u))return u;if(u.startsWith("https://"))for(Element el:get(u).select("video[src],source[src]"))if(media(el.absUrl("src")))return el.absUrl("src");}catch(Exception ignored){}}
 throw new Exception();}
 @JavascriptInterface public void play(String id){JSONObject o=records.get(id);if(o==null)return;runOnUiThread(()->{if(screen!=null)return;int g=++generation;nativeFrame=false;mirrorIndex=0;getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);screen=new PlayerView(this);screen.setBackgroundColor(0xff000000);screen.setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS);screen.setControllerAutoShow(false);screen.hideController();frame.addView(screen);home.setVisibility(View.INVISIBLE);screen.requestFocus();getWindow().getDecorView().setSystemUiVisibility(5894);
 if((o.optString("url").isEmpty() || key(o.optString("title")).equals("suryamovies")) && !o.optString("page").isEmpty()){openEmbedded(o);return;}watchStartup(o,g);pool.execute(()->{try{String url=resolve(o);runOnUiThread(()->{if(g!=generation||isDestroyed())return;DefaultHttpDataSource.Factory http=new DefaultHttpDataSource.Factory().setUserAgent(UA);if(!o.optString("page").isEmpty())http.setDefaultRequestProperties(Collections.singletonMap("Referer",o.optString("page")));player=new ExoPlayer.Builder(this).setMediaSourceFactory(new DefaultMediaSourceFactory(http)).build();player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon().setPreferredAudioLanguage(o.optString("language").equals("Malayalam")?"ml":o.optString("language").equals("Hindi")?"hi":o.optString("language").equals("Tamil")?"ta":"en").setForceHighestSupportedBitrate(true).build());screen.setPlayer(player);screen.setControllerAutoShow(false);player.addListener(new Player.Listener(){public void onRenderedFirstFrame(){if(g==generation)nativeFrame=true;}public void onPlayerError(PlaybackException ex){if(g==generation)failed(o);}});player.setMediaItem(new MediaItem.Builder().setUri(url).setMimeType(Uri.decode(url).toLowerCase(Locale.ROOT).contains(".mpd")?MimeTypes.APPLICATION_MPD:MimeTypes.APPLICATION_M3U8).build());player.prepare();player.play();});}catch(Exception e){runOnUiThread(()->{if(g==generation&&!isDestroyed())failed(o);});}});});}
 void failed(JSONObject o){
 if(embedded==null && o.optString("page").startsWith(SITE+"/live/")){openEmbedded(o);return;}
 showFailure(o);
 }
 void openEmbedded(JSONObject o){
 if(player!=null){player.release();player=null;}
 int token=++generation;
 String page=o.optString("page");
 embedded=new WebView(this); WebView view=embedded;
 view.setBackgroundColor(0xff000000);view.setVisibility(View.INVISIBLE);
 WebSettings settings=view.getSettings();settings.setJavaScriptEnabled(true);settings.setDomStorageEnabled(true);
 settings.setAllowFileAccess(false);settings.setAllowContentAccess(false);settings.setMediaPlaybackRequiresUserGesture(false);
 settings.setSupportMultipleWindows(true);settings.setJavaScriptCanOpenWindowsAutomatically(false);
 android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(view,true);
 if(androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.DOCUMENT_START_SCRIPT)){
   androidx.webkit.WebViewCompat.addDocumentStartJavaScript(view,MEDIA_EVENTS,Collections.singleton("*"));
 }
 view.setWebChromeClient(new WebChromeClient(){
   public boolean onConsoleMessage(ConsoleMessage message){
     if("KT_MEDIA_FAILED".equals(message.message()) && token==generation){
       retryMirror(view,o,token);
     }
     return super.onConsoleMessage(message);
   }
 });
 frame.addView(view);
 view.setWebViewClient(new WebViewClient(){
 public boolean shouldOverrideUrlLoading(WebView w,WebResourceRequest req){return req.isForMainFrame() && !page.equals(req.getUrl().toString());}
 public WebResourceResponse shouldInterceptRequest(WebView w,WebResourceRequest req){
 String h=req.getUrl().getHost();if(h!=null && (h.endsWith(".doubleclick.net")||h.endsWith(".googlesyndication.com")||h.equals("googlesyndication.com")))
 return new WebResourceResponse("text/plain","UTF-8",new java.io.ByteArrayInputStream(new byte[0]));return null;}
 public void onPageFinished(WebView w,String loaded){if(token!=generation||!page.equals(loaded))return;
 String optTitle=o.optString("option");String title=JSONObject.quote(optTitle.isEmpty()?o.optString("title"):optTitle),num=JSONObject.quote(o.optString("num"));
 String selectMirror="const norm=s=>s.trim().toLowerCase().replace(/\\s*[-–]?\\s*stream\\s*\\d+$/i,'').trim();"
    +"const family=s=>norm(s).replace(/(?:\\s+(?:hd|sd|apac|de|usa|uk|me|au))+$/g,'');"
    +"const label=x=>norm(x.querySelector('.title')?.textContent||'');"
    +"const anchor=opts.find(x=>label(x)===norm(title)&&x.dataset.nume===num)||opts.find(x=>label(x)===norm(title))||(!num&&opts[0]);"
    +"const options=anchor?[anchor,...opts.filter(x=>x!==anchor&&label(x)===label(anchor)),...opts.filter(x=>label(x)!==label(anchor)&&family(label(x))===family(label(anchor)))]:[];"
    +"document.documentElement.dataset.ktMirrors=options.length;const opt=options["+mirrorIndex+"];";
 String script="(async()=>{try{const opts=[...document.querySelectorAll('li[data-post][data-nume]')], title="+title+",num="+num+";"+selectMirror+"if(!opt)return;const body=new URLSearchParams({action:'doo_player_ajax',post:opt.dataset.post,type:opt.dataset.type,nume:opt.dataset.nume});const resp=await fetch('/wp-admin/admin-ajax.php',{method:'POST',body});const val=(await resp.json()).embed_url;if(typeof val!=='string')return;const el=new DOMParser().parseFromString(val,'text/html').querySelector('iframe[src],video[src],source[src]');const u=new URL(el?el.getAttribute('src'):val,location.href);if(u.protocol!=='https:')return;const f=document.createElement('iframe');f.setAttribute('sandbox','allow-scripts allow-same-origin allow-presentation');f.allow='autoplay; encrypted-media; fullscreen';f.setAttribute('allowfullscreen','');f.style='position:fixed;inset:0;width:100%;height:100%;border:0;background:black;z-index:2147483647';document.body.replaceChildren(f);document.documentElement.style='background:black;overflow:hidden';window.ktSurface=f;f.onload=()=>{document.documentElement.dataset.ktPlayerReady='1'};f.src=u.href;}catch(e){}})()";
 // Mollywood Plus uses its own click handler to initialize the selected player.
 // Keep the page hidden and expose only its playback surface.
 if(page.endsWith("/mollywood-plus/") || page.contains("/kollywood") || page.contains("/bollywood") || page.contains("/hollywood") || (!o.optString("num").isEmpty() && !page.endsWith("/mollywood-tv/"))){
 String original=script;
 String siteClick="(()=>{const opts=Array.from(document.querySelectorAll('li[data-post][data-nume]'));const title="+title+",num="+num+";"+selectMirror+"if(!opt)return false;const sel='.pframe iframe,.embed iframe,#player iframe,.playex iframe,.source-box iframe,#dooplay_player_response iframe,.pframe video,.embed video,#player video,.playex video,.source-box video,#dooplay_player_response video';const previous=new Map(Array.from(document.querySelectorAll(sel),e=>[e,e.currentSrc||e.src]));opt.click();let tries=0;const timer=setInterval(()=>{const el=Array.from(document.querySelectorAll(sel)).find(e=>{const src=e.currentSrc||e.src;return src && src!=='about:blank' && (!previous.has(e)||previous.get(e)!==src)});if(!el){if(++tries>=25){clearInterval(timer);"+original+";}return;}clearInterval(timer);window.ktSurface=el;let n=el;while(n&&n!==document.documentElement){for(const other of n.parentElement.children){if(other!==n)other.style.setProperty('display','none','important')}for(const [k,v] of Object.entries({position:'fixed',inset:'0',width:'100vw',height:'100vh',margin:'0',padding:'0',display:'block',transform:'none'})){n.style.setProperty(k,v,'important')}n=n.parentElement}if(el.tagName==='VIDEO'){el.muted=false;el.play().catch(()=>{})}document.documentElement.dataset.ktPlayerReady='1';},200);return true})()";
 w.evaluateJavascript(siteClick,value->{if(token==generation && !"true".equals(value))w.evaluateJavascript(original,null);});
 }else w.evaluateJavascript(script,null);
 }});view.loadUrl(page);waitForEmbed(view,o,token,0);
 }
 void retryMirror(WebView view,JSONObject channel,int token){
   view.evaluateJavascript("Number(document.documentElement.dataset.ktMirrors||0)",count->{
     if(token!=generation||isDestroyed())return;
     int total;try{total=Integer.parseInt(count);}catch(NumberFormatException e){total=0;}
     if(mirrorIndex+1>=total){showFailure(channel);return;}
     mirrorIndex++;generation++;frame.removeView(view);view.stopLoading();view.destroy();embedded=null;
     openEmbedded(channel);
   });
 }
 void waitForEmbed(WebView view,JSONObject o,int token,int attempt){
 view.postDelayed(()->{if(token!=generation||isDestroyed())return;
 view.evaluateJavascript("document.documentElement.dataset.ktPlayerReady==='1'",value->{if(token!=generation)return;
 if("true".equals(value)){view.setVisibility(View.VISIBLE);view.requestFocus();}
 else if(attempt>=29)retryMirror(view,o,token);else waitForEmbed(view,o,token,attempt+1);});},700);}
 void showFailure(JSONObject o){closePlayer();new AlertDialog.Builder(this).setMessage(o.optString("title")+" could not play this source.").setPositiveButton("Back to channels",null).show();}
 void closePlayer(){getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);generation++;if(embedded!=null){WebView v=embedded;embedded=null;frame.removeView(v);v.stopLoading();v.destroy();}if(player!=null){player.release();player=null;}if(screen!=null){frame.removeView(screen);screen=null;}home.setVisibility(View.VISIBLE);home.requestFocus();}
 public void onBackPressed(){if(screen!=null)closePlayer();else super.onBackPressed();}
 protected void onStop(){if(screen!=null)closePlayer();super.onStop();}
 protected void onDestroy(){pool.shutdownNow();home.destroy();super.onDestroy();}
}