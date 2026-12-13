package tv.krishna.launcher;

import android.app.*;
import android.os.Bundle;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;
import org.json.*;
import org.jsoup.Jsoup;
import org.jsoup.nodes.*;
import java.util.*;
import java.util.concurrent.*;

public class TV extends Activity {
 static final String SITE="https://bhoomtv.org";
 static final String UA="Mozilla/5.0 (Linux; Android 11) AppleWebKit/537.36 Chrome/126.0 Mobile Safari/537.36";
 FrameLayout frame;
 WebView home, embedded;
 TextView loading;
 int generation;
 final android.os.Handler timer=new android.os.Handler(android.os.Looper.getMainLooper());
 Future<?> lookup;
 boolean playing, monitoring;
 String monitor;
 ExecutorService pool=Executors.newFixedThreadPool(3);
 Map<String,JSONObject> records=new ConcurrentHashMap<>();
 JSONArray seed;

 String asset(String path){
   try(Scanner reader=new Scanner(getAssets().open(path),"UTF-8")){
     return reader.useDelimiter("\\A").next();
   }catch(Exception e){return "";}
 }
 public void onCreate(Bundle state){
   super.onCreate(state);
   monitor=asset("watch.js");
   monitoring=WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT);
   try{seed=new JSONArray(asset("channels.json"));}catch(JSONException e){seed=new JSONArray();}
   frame=new FrameLayout(this);
   setContentView(frame);
   home=new WebView(this);
   frame.addView(home);
   home.setBackgroundColor(0xff211b1c);
   home.getSettings().setJavaScriptEnabled(true);
   home.getSettings().setAllowContentAccess(false);
   home.setWebViewClient(new WebViewClient(){
     public boolean shouldOverrideUrlLoading(WebView w,String url){return true;}
   });
   home.addJavascriptInterface(this,"TV");
   home.loadUrl("file:///android_asset/home.html");
 }
 void js(String code){runOnUiThread(()->{if(!isDestroyed())home.evaluateJavascript(code,null);});}
 @JavascriptInterface public String channels(){
   JSONArray list=new JSONArray();
   for(int i=0;i<seed.length();i++){
     JSONObject item=seed.optJSONObject(i);if(item==null || "unavailable".equals(item.optString("source")) || (item.optString("page").isEmpty() && item.optString("url").isEmpty()))continue;
     String id=Integer.toString(i);records.put(id,item);
     try{JSONObject tile=new JSONObject();tile.put("id",id);tile.put("title",item.getString("title"));tile.put("language",item.getString("language"));tile.put("logo","logos/"+item.optString("art")+".webp");tile.put("available",!item.optString("source").equals("unavailable"));list.put(tile);}catch(JSONException ignored){}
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

 static class Channel {
   final String page, title, option;
   String post,type;
   Map<String,String> players=new HashMap<>();
   List<String> feeds=new ArrayList<>();
   int index;
   boolean refreshed, retriedEmbed;
   long deadline;
   final JSONObject item;
   Channel(JSONObject item){
     this.item=item;
     page=item.optString("page");
     title=item.optString("title");
     option=item.optString("option");

     post=item.optString("post");
     type=item.optString("type");
     JSONArray ids=item.optJSONArray("feeds");
     JSONObject alternates=item.optJSONObject("alternates");
     for(int i=0;i<ids.length();i++){
       String id=ids.optString(i);
       feeds.add(id);
       String player=i==0?item.optString("player"):alternates==null?"":alternates.optString(id);
       if(player.startsWith("https://"))players.put(id,player);
     }
   }
   String feed(){return feeds.get(index);}
 }
 @JavascriptInterface public void play(String id){
   JSONObject item=records.get(id);
   if(item==null)return;
   runOnUiThread(()->{
     if(loading!=null || isDestroyed())return;
     Channel c=new Channel(item);
     loading=new TextView(this);
     loading.setGravity(Gravity.CENTER);
     loading.setTextColor(0xff9eeaca);
     loading.setTextSize(22);
     loading.setBackgroundColor(0xff211b1c);
     loading.setFocusable(true);
     frame.addView(loading);
     loading.requestFocus();
     home.setVisibility(View.INVISIBLE);
     getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
     getWindow().getDecorView().setSystemUiVisibility(5894);
     begin(c);
   });
 }
 static String family(String label){
   return label.trim().toLowerCase(Locale.ROOT)
     .replaceAll("\\s*[-–]?\\s*stream\\s*\\d+$","")
     .replaceAll("(?:\\s+(?:hd|sd|apac|de|usa|uk|me|au))+$","");
 }
 void refresh(Channel c)throws Exception{
   Document doc=Jsoup.connect(c.page).userAgent(UA).timeout(6500).get();
   List<String> ids=new ArrayList<>();
   for(Element li:doc.select("li[data-post][data-nume]")){
     String name=li.select(".title").text();
     if(!family(name).equals(family(c.option)))continue;
     c.post=li.attr("data-post");
     c.type=li.attr("data-type");
     String number=li.attr("data-nume");
     if(name.equalsIgnoreCase(c.option))ids.add(0,number);else ids.add(number);
   }
   if(ids.isEmpty())throw new Exception("No matching channel");
   c.players.clear();
   c.feeds=ids;
   c.index=0;
 }
 String resolve(Channel c)throws Exception{
   String body=Jsoup.connect(SITE+"/wp-admin/admin-ajax.php").userAgent(UA)
     .referrer(c.page).header("X-Requested-With","XMLHttpRequest").timeout(6500)
     .ignoreContentType(true).data("action","doo_player_ajax","post",c.post,"type",c.type,"nume",c.feed()).post().text();
   String url=new JSONObject(body).getString("embed_url").trim();
   if(url.startsWith("<"))url=Jsoup.parse(url,c.page).selectFirst("iframe[src]").absUrl("src");
   if(url.startsWith("//"))url="https:"+url;
   if(!url.startsWith("https://"))throw new Exception("Invalid player");
   return url;
 }
 void begin(Channel c){
   c.deadline=android.os.SystemClock.elapsedRealtime()+75000;
   start(c,false);
 }
 void start(Channel c,boolean reload){
   int token=++generation;
   timer.removeCallbacksAndMessages(null);
   if(lookup!=null)lookup.cancel(true);
   releaseView();
   playing=false;
   long remaining=c.deadline-android.os.SystemClock.elapsedRealtime();
   if(remaining<=0){unavailable(c);return;}
   timer.postDelayed(()->{if(token==generation && !playing)unavailable(c);},remaining);
   loading.setVisibility(View.VISIBLE);
   loading.requestFocus();
   loading.setText(c.title+(reload?"  ·  Reconnecting…":c.index==0?"  ·  Opening…":"  ·  Trying another stream…"));
   String bundled=reload?null:c.players.remove(c.feed());
   if(bundled!=null){
     open(c,bundled,token,false);
     return;
   }
   Channel next=new Channel(c.item);
   next.index=c.index;
   next.feeds=new ArrayList<>(c.feeds);
   next.post=c.post;
   next.type=c.type;
   next.players=new HashMap<>(c.players);
   next.deadline=c.deadline;
   next.refreshed=c.refreshed;
   next.retriedEmbed=c.retriedEmbed;
   Runnable timeout=()->retry(c,token);
   timer.postDelayed(timeout,reload?11000:6500);
   lookup=pool.submit(()->{
     try{
       if(reload)refresh(next);
       String url=resolve(next);
       runOnUiThread(()->{
         if(token!=generation)return;
         timer.removeCallbacks(timeout);
         open(next,url,token,reload);
       });
     }catch(Exception e){runOnUiThread(()->retry(c,token));}
   });
 }
 void unavailable(Channel c){
   closePlayer();
   new AlertDialog.Builder(this).setMessage(c.title+" couldn't start. Check the TV connection or try again.")
     .setPositiveButton("Try again",(dialog,which)->play(findId(c.item)))
     .setNegativeButton("Back to channels",null).show();
 }
 String findId(JSONObject item){
   for(Map.Entry<String,JSONObject> entry:records.entrySet())
     if(entry.getValue()==item)return entry.getKey();
   return "";
 }
 void retry(Channel c,int token){
   if(token!=generation || isDestroyed())return;
   if(playing)c.deadline=android.os.SystemClock.elapsedRealtime()+75000;
   if(c.index+1<c.feeds.size()){
     c.index++;
     start(c,false);
   }else if(!c.refreshed){
     c.refreshed=true;
     start(c,true);
   }else unavailable(c);
 }
 void open(Channel c,String url,int token,boolean fallback){
   boolean wrapped=monitoring && (fallback || "nxliv.com".equalsIgnoreCase(android.net.Uri.parse(url).getHost()));
   WebView view=new WebView(this);
   Runnable failure=()->{
     if(token!=generation||embedded!=view)return;
     if(monitoring && !playing && !wrapped && !c.retriedEmbed){
       c.retriedEmbed=true;
       releaseView();
       open(c,url,token,true);
     }else retry(c,token);
   };
   embedded=view;
   view.setBackgroundColor(0xff211b1c);
   WebSettings settings=view.getSettings();
   settings.setCacheMode(WebSettings.LOAD_DEFAULT);
   settings.setJavaScriptEnabled(true);
   settings.setDomStorageEnabled(true);
   settings.setAllowFileAccess(false);
   settings.setAllowContentAccess(false);
   settings.setMediaPlaybackRequiresUserGesture(false);
   settings.setSupportMultipleWindows(true);
   settings.setJavaScriptCanOpenWindowsAutomatically(false);
   CookieManager.getInstance().setAcceptThirdPartyCookies(view,true);
   if(monitoring)WebViewCompat.addDocumentStartJavaScript(view,monitor,Collections.singleton("*"));
   final long[] progress={android.os.SystemClock.elapsedRealtime()};
   view.setWebViewClient(new WebViewClient(){
     public void onLoadResource(WebView w,String resource){
       if(resource.contains(".js") || resource.contains(".m3u8") || resource.contains(".mpd") ||
          resource.contains(".ts") || resource.contains(".m4s") || resource.contains(".mp4"))
         progress[0]=android.os.SystemClock.elapsedRealtime();
     }
     public void onPageFinished(WebView w,String loaded){
       if(token!=generation || embedded!=w)return;
       if(!monitoring&&!wrapped)w.evaluateJavascript(monitor,null);
     }
     public void onReceivedError(WebView w,WebResourceRequest req,WebResourceError err){
       if(req.isForMainFrame()&&embedded==w)timer.post(failure);
     }
     public void onReceivedHttpError(WebView w,WebResourceRequest req,WebResourceResponse res){
       if(req.isForMainFrame()&&embedded==w)timer.post(failure);
     }
     public boolean onRenderProcessGone(WebView w,RenderProcessGoneDetail detail){
       if(embedded==w)timer.post(failure);
       return true;
     }
     public boolean shouldOverrideUrlLoading(WebView w,WebResourceRequest request){
       if(!"https".equals(request.getUrl().getScheme()))return true;
       if(!request.isForMainFrame())return false;
       return wrapped || !android.net.Uri.parse(url).getPath().equals(request.getUrl().getPath())
         || !android.net.Uri.parse(url).getAuthority().equals(request.getUrl().getAuthority());
     }
     public WebResourceResponse shouldInterceptRequest(WebView w,WebResourceRequest req){
       String h=req.getUrl().getHost();
       if(h!=null && h.matches("(.+\\.)?(doubleclick\\.net|googlesyndication\\.com|adsterra\\.com|popads\\.net|googletagmanager\\.com)"))
         return new WebResourceResponse("text/plain","UTF-8",new java.io.ByteArrayInputStream(new byte[0]));
       return null;
     }
   });
   view.setWebChromeClient(new WebChromeClient(){
     public boolean onConsoleMessage(ConsoleMessage msg){
       if(token!=generation||view!=embedded)return true;
       if("kt:failed".equals(msg.message()))timer.post(failure);
       if("kt:playing".equals(msg.message())&&!playing){
         playing=true;
         timer.removeCallbacksAndMessages(null);
         loading.setVisibility(View.GONE);
         view.requestFocus();
         view.postDelayed(()->{
           if(token!=generation)return;
           c.refreshed=false;
           c.retriedEmbed=false;
         },20000);
       }
       return true;
     }
   });
   frame.addView(view,frame.indexOfChild(loading));
   String html="<!doctype html><style>body{margin:0;background:#211b1c}iframe{border:0;width:100%;height:100%;position:fixed}</style>"
     +"<iframe allow='autoplay; encrypted-media; fullscreen' allowfullscreen sandbox='allow-scripts allow-same-origin allow-presentation'></iframe>"
     +"<script>const f=document.querySelector('iframe');window.addEventListener('message',e=>{if(e.source===f.contentWindow && (e.data==='kt:failed'||e.data==='kt:playing'))console.info(e.data)});"
     +"f.src="+JSONObject.quote(url).replace("<","\\u003c")+";</script>";
   if(wrapped)view.loadDataWithBaseURL(c.page,html,"text/html","UTF-8",null);
   else {
     android.net.Uri address=android.net.Uri.parse(url);
     if("bhoomtv.org".equals(address.getHost()) && "/jwplayer/".equals(address.getPath()))
       address=address.buildUpon().appendQueryParameter("_kt",Long.toString(System.currentTimeMillis())).build();
     view.loadUrl(address.toString(),Collections.singletonMap("Referer",c.page));
   }
   timer.postDelayed(()->{
     if(token!=generation||playing||embedded!=view)return;
     loading.setVisibility(View.GONE);
     view.requestFocus();
   },2200);
   timer.postDelayed(new Runnable(){
     public void run(){
       if(token!=generation||embedded!=view||playing)return;
       long idle=android.os.SystemClock.elapsedRealtime()-progress[0];
       if(idle>=18000)failure.run();
       else timer.postDelayed(this,18000-idle);
     }
   },18000);
 }
 void releaseView(){
   if(embedded==null)return;
   WebView old=embedded;
   embedded=null;
   frame.removeView(old);
   old.stopLoading();
   old.destroy();
 }
 void closePlayer(){
   generation++;
   timer.removeCallbacksAndMessages(null);
   if(lookup!=null)lookup.cancel(true);
   getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
   releaseView();
   if(loading!=null)frame.removeView(loading);
   loading=null;
   home.setVisibility(View.VISIBLE);
   home.requestFocus();
 }
 public void onBackPressed(){if(loading!=null)closePlayer();else super.onBackPressed();}
 protected void onResume(){
   super.onResume();
   if(embedded!=null)embedded.onResume();
 }
 protected void onStop(){if(loading!=null)closePlayer();super.onStop();}
 protected void onDestroy(){pool.shutdownNow();home.destroy();super.onDestroy();}
}
