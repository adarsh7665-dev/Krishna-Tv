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
   boolean refreshed;
   Channel(JSONObject item){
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
     String last=getPreferences(0).getString(c.page+c.option,"");
     if(!last.equals(c.feed()) && c.feeds.remove(last)){

       c.feeds.add(0,last);
     }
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
     start(c,false);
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
 void start(Channel c,boolean reload){
   int token=++generation;
   releaseView();
   playing=false;
   loading.setVisibility(View.VISIBLE);
   loading.requestFocus();
   loading.setText(c.title+(reload?"  ·  Reconnecting…":c.index==0?"  ·  Opening…":"  ·  Trying another stream…"));
   String bundled=reload?null:c.players.remove(c.feed());
   if(bundled!=null){
     open(c,bundled,token);
     return;
   }
   pool.execute(()->{
     try{
       if(reload)refresh(c);
       String url=resolve(c);
       runOnUiThread(()->{if(token==generation)open(c,url,token);});
     }catch(Exception e){runOnUiThread(()->retry(c,token));}
   });
 }
 void retry(Channel c,int token){
   if(token!=generation || isDestroyed())return;
   if(c.index+1<c.feeds.size()){
     c.index++;
     start(c,false);
   }else if(!c.refreshed){
     c.refreshed=true;
     start(c,true);
   }else{
     closePlayer();
     new AlertDialog.Builder(this).setMessage(c.title+" is unavailable right now.")
       .setPositiveButton("Back to channels",null).show();
   }
 }
 void open(Channel c,String url,int token){
   WebView view=new WebView(this);
   embedded=view;
   view.setBackgroundColor(0xff211b1c);
   WebSettings settings=view.getSettings();
   settings.setJavaScriptEnabled(true);
   settings.setDomStorageEnabled(true);
   settings.setAllowFileAccess(false);
   settings.setAllowContentAccess(false);
   settings.setMediaPlaybackRequiresUserGesture(false);
   settings.setSupportMultipleWindows(true);
   settings.setJavaScriptCanOpenWindowsAutomatically(false);
   CookieManager.getInstance().setAcceptThirdPartyCookies(view,true);
   if(monitoring)WebViewCompat.addDocumentStartJavaScript(view,monitor,Collections.singleton("*"));
   view.setWebViewClient(new WebViewClient(){
     public void onPageFinished(WebView w,String loaded){
       if(token!=generation||playing||!monitoring)return;
       w.postDelayed(()->{if(token==generation&&!playing)retry(c,token);},20000);
     }
     public boolean shouldOverrideUrlLoading(WebView w,WebResourceRequest request){
       return request.isForMainFrame() || !"https".equals(request.getUrl().getScheme());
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
       if(token!=generation)return true;
       if("kt:failed".equals(msg.message()))view.post(()->retry(c,token));
       if("kt:playing".equals(msg.message())&&!playing){
         playing=true;
         loading.setVisibility(View.GONE);
         view.requestFocus();
         view.postDelayed(()->{
           if(token!=generation)return;
           c.refreshed=false;
           getPreferences(0).edit().putString(c.page+c.option,c.feed()).apply();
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
   view.loadDataWithBaseURL(c.page,html,"text/html","UTF-8",null);
   view.postDelayed(()->{
     if(token!=generation||playing)return;
     loading.setVisibility(View.GONE);
     view.requestFocus();
   },2200);
   view.postDelayed(()->{if(token==generation && monitoring && !playing)retry(c,token);},65000);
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
   getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
   releaseView();
   if(loading!=null)frame.removeView(loading);
   loading=null;
   home.setVisibility(View.VISIBLE);
   home.requestFocus();
 }
 public void onBackPressed(){if(loading!=null)closePlayer();else super.onBackPressed();}
 protected void onStop(){if(loading!=null)closePlayer();super.onStop();}
 protected void onDestroy(){pool.shutdownNow();home.destroy();super.onDestroy();}
}
