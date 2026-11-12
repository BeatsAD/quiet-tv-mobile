package home.quiet.components;

import android.app.ActivityManager;
import android.content.*;
import android.os.*;
import androidx.core.util.AtomicFile;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import javax.net.ssl.HttpsURLConnection;
import org.json.*;

/** Two opt-in components. Downloading never starts a node or changes wallpaper selection. */
public final class ComponentRepository {
    public static final String INDEX="https://github.com/BeatsAD/quiet-tv/releases/download/v2.0.0/QuietTV_components.json";
    public interface Listener {void changed();}
    private static ComponentRepository instance;
    public static synchronized ComponentRepository get(Context context){if(instance==null)instance=new ComponentRepository(context);return instance;}
    private final Context context;private final String target;private final File root;private final SharedPreferences preferences;
    private final Handler main=new Handler(Looper.getMainLooper());private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final Set<Listener> listeners=new CopyOnWriteArraySet<>();private final Map<String,State> states=new HashMap<>();
    private final Map<String,File> ready=new HashMap<>();private final Map<String,ComponentManifest.Artifact> installed=new HashMap<>();
    private final Map<String,Long> records=new HashMap<>();private final Set<String> restoring=new HashSet<>();
    private ComponentManifest catalog;private String loadedHash="";private boolean refreshing,refreshed;
    private static final class State {volatile String state="missing",message="",task="";volatile long received,total;volatile boolean cancelled;}
    private ComponentRepository(Context supplied){
        context=supplied.getApplicationContext();target=context.getPackageName().startsWith("home.quiet.mobile")?"phone":"tv";root=new File(context.getFilesDir(),"components");preferences=context.getSharedPreferences("optional-components-v1",Context.MODE_PRIVATE);
        for(String id:new String[]{"weather","tailscale"}){State s=new State();if(preferences.getBoolean(id+".working",false)){s.state="failed";s.message="上次下载已中断，请重新下载";}states.put(id,s);}
        worker.execute(()->{for(String id:new String[]{"weather","tailscale"})restore(id);notifyChanged();});
    }
    public void add(Listener listener){listeners.add(listener);listener.changed();refresh();}
    public void remove(Listener listener){listeners.remove(listener);}
    public synchronized void refresh(){if(refreshing||refreshed||!reason("weather").isEmpty()&&!reason("tailscale").isEmpty())return;refreshing=true;worker.execute(()->{try{ComponentManifest found=ComponentManifest.verify(fetch(INDEX,ComponentManifest.MAX_BYTES),key(),preferences.getLong("revision",0));synchronized(this){catalog=found;}}catch(IOException e){for(State s:states.values())if(s.state.equals("missing"))s.message=e.getMessage();}finally{synchronized(this){refreshing=false;refreshed=true;}notifyChanged();}});}
    private void notifyChanged(){main.post(()->{for(Listener listener:listeners)listener.changed();});}
    public String reason(String id){
        if(!id.equals("weather")&&!id.equals("tailscale"))return "不支持的组件";
        if(id.equals("tailscale")){if(Build.VERSION.SDK_INT<26)return "需要64位安卓8及以上系统";if(!android.os.Process.is64Bit()||!Arrays.asList(Build.SUPPORTED_ABIS).contains("arm64-v8a"))return "需要ARM64应用运行环境";return "";}
        if(!target.equals("tv"))return "天气资源保存在电视";
        if(Build.VERSION.SDK_INT<21)return "当前系统不支持动态天气";
        ActivityManager manager=(ActivityManager)context.getSystemService(Context.ACTIVITY_SERVICE);
        if(manager==null||manager.isLowRamDevice()||manager.getDeviceConfigurationInfo().reqGlEsVersion<0x30000)return "当前设备不支持动态天气效果";return "";
    }
    public synchronized boolean isReady(String id){File record=new File(root,id+".json");if(record.isFile()&&!Long.valueOf(record.lastModified()).equals(records.get(id))&&restoring.add(id))worker.execute(()->{try{restore(id);}finally{synchronized(this){restoring.remove(id);}notifyChanged();}});return reason(id).isEmpty()&&ready.containsKey(id);}
    public static final class Resources {
        private final File directory;private final ComponentManifest.Artifact artifact;
        private Resources(File directory,ComponentManifest.Artifact artifact){this.directory=directory;this.artifact=artifact;}
        public File file(String name)throws IOException{ComponentManifest.Entry entry=artifact.files.get(name);if(entry==null)throw new IOException("组件不包含此资源");File f=new File(directory,name);if(!f.isFile()||f.length()!=entry.bytes)throw new IOException("组件资源不完整");return f;}
    }
    public synchronized Resources resources(String id)throws IOException{if(!isReady(id))throw new IOException("需要先下载资源才能使用");return new Resources(ready.get(id),installed.get(id));}
    public synchronized File file(String id,String name)throws IOException{
        ComponentManifest.Artifact a=installed.get(id);File directory=ready.get(id);
        if(directory==null||a==null||!a.files.containsKey(name))throw new IOException("需要先下载组件才能使用");File f=new File(directory,name);
        if(!f.isFile()||f.length()!=a.files.get(name).bytes)throw new IOException("组件文件不完整，请重新下载");return f;
    }
    public synchronized JSONObject state(String id){
        State s=states.get(id);if(s==null)throw new IllegalArgumentException("component");String reason=reason(id);ComponentManifest.Artifact a=catalog==null?installed.get(id):catalog.select(target,id);
        try{return new JSONObject().put("id",id).put("target",target).put("supported",reason.isEmpty()).put("reason",reason)
            .put("state",reason.isEmpty()?s.state:"unsupported").put("message",s.message).put("taskId",s.task).put("ready",isReady(id)).put("version",a==null?"":a.version)
            .put("downloadedBytes",s.received).put("totalBytes",s.total>0?s.total:a==null?0:a.bytes).put("expandedBytes",a==null?0:a.expandedBytes).put("updatePending",id.equals("tailscale")&&!loadedHash.isEmpty()&&installed.get(id)!=null&&!loadedHash.equals(installed.get(id).sha256));
        }catch(JSONException e){throw new IllegalStateException(e);}
    }
    public synchronized JSONObject snapshot(){try{return new JSONObject().put("hostApi",1).put("weather",state("weather")).put("tailscale",state("tailscale"));}catch(JSONException e){throw new IllegalStateException(e);}}
    public synchronized String start(String id)throws IOException{
        if(!reason(id).isEmpty())throw new IOException(reason(id));State s=states.get(id);
        if(Arrays.asList("downloading","checking","verifying").contains(s.state))return s.task;
        s.task=UUID.randomUUID().toString();s.state="checking";s.message="正在读取组件信息";s.received=0;s.total=0;s.cancelled=false;preferences.edit().putBoolean(id+".working",true).apply();notifyChanged();worker.execute(()->download(id,s));return s.task;
    }
    public synchronized void cancel(String id){State s=states.get(id);if(s!=null&&Arrays.asList("downloading","checking","verifying").contains(s.state))s.cancelled=true;}
    private void alive(State s)throws IOException{if(s.cancelled)throw new InterruptedIOException("下载已取消");}
    private void download(String id,State s){
        HttpsURLConnection active=null;
        try{
            alive(s);byte[] envelope=fetch(INDEX,ComponentManifest.MAX_BYTES);ComponentManifest index=ComponentManifest.verify(envelope,key(),preferences.getLong("revision",0));
            ComponentManifest.Artifact a=index.select(target,id);if(a==null)throw new IOException("当前组件尚未发布");if(Build.VERSION.SDK_INT<a.minSdk)throw new IOException("当前系统不支持此组件");
            synchronized(this){catalog=index;s.total=a.bytes;if(installed.containsKey(id)&&ready.containsKey(id)&&installed.get(id).sha256.equals(a.sha256)){s.state="ready";s.message="组件已是当前版本";s.received=a.bytes;return;}s.state="downloading";s.message="正在下载";}notifyChanged();
            if(!root.isDirectory()&&!root.mkdirs())throw new IOException("无法创建组件目录");
            if(root.getUsableSpace()<a.bytes+a.expandedBytes+4L*1024*1024)throw new IOException("设备空间不足，请释放空间后重试");
            File archive=new File(root,"download-"+s.task+".zip");active=connect(a.url);String declared=active.getHeaderField("Content-Length");if(declared!=null&&Long.parseLong(declared)!=a.bytes)throw new IOException("组件下载长度不匹配");
            long received=0,last=0;try(InputStream input=active.getInputStream();FileOutputStream output=new FileOutputStream(archive)){
                byte[] b=new byte[32768];int n;while((n=input.read(b))!=-1){alive(s);received+=n;if(received>a.bytes)throw new IOException("组件下载大小超限");output.write(b,0,n);s.received=received;long now=SystemClock.elapsedRealtime();if(now-last>150){last=now;notifyChanged();}}output.getFD().sync();
            }
            if(received!=a.bytes)throw new IOException("组件下载未完成");alive(s);s.state="verifying";s.message="正在校验";notifyChanged();
            File directory=ComponentFiles.install(root,archive,a,()->alive(s));alive(s);
            JSONObject receipt=new JSONObject().put("directory",directory.getName()).put("envelope",new String(envelope,"UTF-8"));AtomicFile record=new AtomicFile(new File(root,id+".json"));FileOutputStream out=record.startWrite();
            try{out.write(receipt.toString().getBytes("UTF-8"));record.finishWrite(out);}catch(Exception e){record.failWrite(out);throw e;}
            synchronized(this){ready.put(id,directory);installed.put(id,a);records.put(id,new File(root,id+".json").lastModified());s.state="ready";s.message=id.equals("weather")?"已下载，可在桌面显示中选择天气":"组件已就绪，继续登录与绑定";}
            preferences.edit().putLong("revision",index.revision).apply();
        }catch(Exception e){s.state=s.cancelled?"cancelled":"failed";s.message=s.cancelled?"下载已取消":e instanceof IOException?e.getMessage():"组件未能完成校验，请重试";}
        finally{if(active!=null)active.disconnect();preferences.edit().putBoolean(id+".working",false).apply();notifyChanged();}
    }
    private void restore(String id){
        File record=new File(root,id+".json");if(!record.isFile())return;
        try{
            JSONObject j=new JSONObject(new String(ComponentFiles.read(new AtomicFile(record).openRead(),ComponentManifest.MAX_BYTES*2),"UTF-8"));ComponentManifest index=ComponentManifest.verify(j.getString("envelope").getBytes("UTF-8"),key(),0);ComponentManifest.Artifact a=index.select(target,id);
            String name=j.getString("directory");if(a==null||!name.matches(id+"-[a-zA-Z0-9.-]{1,100}"))throw new IOException("组件记录无效");if(!reason(id).isEmpty()){synchronized(this){records.put(id,record.lastModified());}return;}File directory=new File(root,name);ComponentFiles.verify(directory,a);
            synchronized(this){ready.put(id,directory);installed.put(id,a);records.put(id,record.lastModified());State s=states.get(id);s.state="ready";s.message="已下载";s.total=a.bytes;s.received=a.bytes;}
        }catch(Exception e){synchronized(this){records.put(id,record.lastModified());ready.remove(id);installed.remove(id);}State s=states.get(id);s.state="failed";s.message="本地组件无法验证，请重新下载";}
    }
    public synchronized void loadCore()throws IOException{
        if(!loadedHash.isEmpty())return;if(!isReady("tailscale"))throw new IOException("需要先下载组网组件");File library=file("tailscale","libquietremote.so");
        try{System.load(library.getAbsolutePath());loadedHash=installed.get("tailscale").sha256;}catch(UnsatisfiedLinkError|SecurityException e){throw new IOException("组网组件无法在此设备加载，请重新下载",e);}
    }
    private byte[] key()throws IOException{return ComponentFiles.read(context.getAssets().open("components/public-key.der"),4096);}
    private byte[] fetch(String url,int limit)throws IOException{HttpsURLConnection c=connect(url);try{return ComponentFiles.read(c.getInputStream(),limit);}finally{c.disconnect();}}
    private HttpsURLConnection connect(String url)throws IOException{
        for(int n=0;n<5;n++){
            URI u;try{u=new URI(url);}catch(Exception e){throw new IOException("下载地址无效",e);}
            String host=u.getHost();if(!"https".equals(u.getScheme())||u.getUserInfo()!=null||u.getPort()!=-1||!("github.com".equals(host)||"release-assets.githubusercontent.com".equals(host)||"objects.githubusercontent.com".equals(host)))throw new IOException("下载来源不受支持");
            HttpsURLConnection c=(HttpsURLConnection)new URL(url).openConnection();c.setInstanceFollowRedirects(false);c.setConnectTimeout(12000);c.setReadTimeout(15000);c.setRequestProperty("Accept-Encoding","identity");int status=c.getResponseCode();
            if(status>=300&&status<400){String location=c.getHeaderField("Location");c.disconnect();if(location==null)throw new IOException("组件下载重定向无效");url=u.resolve(location).toString();continue;}
            if(status!=200){c.disconnect();throw new IOException(status==404?"组件尚未发布，请稍后重试":"下载失败，请检查网络后重试");}return c;
        }throw new IOException("组件下载重定向过多");
    }
}
