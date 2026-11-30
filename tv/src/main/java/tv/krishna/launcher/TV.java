package tv.krishna.launcher;
import android.app.*;
import android.os.Bundle;
import android.graphics.Color;
import android.net.Uri;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import org.json.JSONObject;

public class TV extends Activity {
 final String base="https://bhoomtv.org";
 final String[] sections={"malayalam","hindi","tamil","movie-channels"};
 final String[] names={"Malayalam","Hindi","Tamil","Movies"};
 WebView web; FrameLayout frame; LinearLayout nav; View full; WebChromeClient.CustomViewCallback callback;
 String script; String directory; String selected="";
 boolean listing(String url){return url!=null && url.startsWith(base+"/channel/");}
 @Override public void onCreate(Bundle state){
  super.onCreate(state);
  try(Scanner sc=new Scanner(getAssets().open("catalog.js"),"UTF-8")){script=sc.useDelimiter("\\A").next();}
  catch(IOException e){throw new IllegalStateException(e);}
  LinearLayout root=new LinearLayout(this);root.setOrientation(1);root.setBackgroundColor(Color.rgb(16,31,34));setContentView(root);
  nav=new LinearLayout(this);root.addView(nav);TextView brand=new TextView(this);brand.setText("  KrishnaTV   ");brand.setTextSize(24);brand.setTextColor(-1);nav.addView(brand);
  for(int i=0;i<names.length;i++){final int n=i;Button b=new Button(this);b.setText(names[i]);b.setAllCaps(false);nav.addView(b);b.setOnClickListener(v->{selected="";open(base+"/channel/"+sections[n]+"/");});}
  frame=new FrameLayout(this);root.addView(frame,new LinearLayout.LayoutParams(-1,0,1));web=new WebView(this);frame.addView(web);
  WebSettings settings=web.getSettings();settings.setJavaScriptEnabled(true);settings.setDomStorageEnabled(true);settings.setAllowFileAccess(false);settings.setAllowContentAccess(false);settings.setMediaPlaybackRequiresUserGesture(false);
  CookieManager.getInstance().setAcceptThirdPartyCookies(web,true);
  web.setWebChromeClient(new WebChromeClient(){
   public void onShowCustomView(View view,CustomViewCallback c){if(full!=null){c.onCustomViewHidden();return;}full=view;callback=c;nav.setVisibility(View.GONE);web.setVisibility(View.GONE);frame.addView(view,new FrameLayout.LayoutParams(-1,-1));}
   public void onHideCustomView(){closeFull();}
  });
  web.setWebViewClient(new WebViewClient(){
   @Override public boolean shouldOverrideUrlLoading(WebView w,String url){return navigate(url);}
   @Override public boolean shouldOverrideUrlLoading(WebView w,WebResourceRequest req){return req.isForMainFrame() && navigate(req.getUrl().toString());}
   public void onPageFinished(WebView w,String url){
    if(!base.substring(8).equals(Uri.parse(url).getHost()))return;
    if(listing(url)){directory=url;w.evaluateJavascript("window.krishnaFocus="+JSONObject.quote(selected)+";",null);}
    w.evaluateJavascript(script,null);w.requestFocus();
   }
   public void onReceivedError(WebView w,WebResourceRequest r,WebResourceError e){if(r.isForMainFrame()&&!isFinishing())new AlertDialog.Builder(TV.this).setMessage("The channel page could not load.").setPositiveButton("Retry",(d,i)->w.reload()).setNegativeButton("Back",(d,i)->onBackPressed()).show();}
  });
  open(base+"/channel/malayalam/");
 }
 boolean navigate(String url){Uri u=Uri.parse(url);if(!"https".equals(u.getScheme())||!"bhoomtv.org".equals(u.getHost()))return true;
 if(listing(web.getUrl()) && !listing(url))selected=url;return false;}
 void open(String url){directory=url;web.loadUrl(url);}
 void closeFull(){if(full!=null){frame.removeView(full);full=null;web.setVisibility(View.VISIBLE);nav.setVisibility(View.VISIBLE);callback.onCustomViewHidden();}}
 @Override public void onBackPressed(){
 if(full!=null){closeFull();return;}
 if(!listing(web.getUrl()) && directory!=null){web.loadUrl(directory);return;}
 if(web.canGoBack() && listing(web.getUrl()) && web.getUrl().contains("/page/")){String u=web.getUrl();java.util.regex.Matcher m=java.util.regex.Pattern.compile("/page/(\\d+)/?$").matcher(u);if(m.find()){int n=Integer.parseInt(m.group(1));open(u.substring(0,m.start())+(n<=2?"/":"/page/"+(n-1)+"/"));return;}}
 super.onBackPressed();}
 @Override protected void onPause(){web.onPause();super.onPause();}
 @Override protected void onResume(){super.onResume();if(web!=null)web.onResume();}
}
