package de.imdblense.direct;

import android.app.*;
import android.app.usage.*;
import android.content.*;
import android.graphics.*;
import android.hardware.display.*;
import android.media.*;
import android.media.projection.*;
import android.os.*;
import android.util.Base64;
import android.util.Log;
import android.view.*;
import android.widget.Toast;
import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.*;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;
import java.io.*;
import java.nio.*;
import java.util.*;
import java.util.concurrent.*;

public final class ScanService extends Service {
    static boolean active;
    static final String TAG="LenseDirect";
    final Handler ui=new Handler(Looper.getMainLooper());
    final HandlerThread frames=new HandlerThread("frames");
    /** One OCR at a time (OCR in parallel only slows each read on the stick): focused ML Kit reads first,
     *  then RapidOCR second opinions, then preloads of the half-visible rows. Network lookups run alongside. */
    final ThreadPoolExecutor worker=new ThreadPoolExecutor(1,1,0,TimeUnit.MILLISECONDS,new PriorityBlockingQueue<>());
    final ExecutorService net=Executors.newFixedThreadPool(3);
    static final int STARTUP=-1, FOCUS=0, SECOND=1, PRELOAD=2;
    private static final java.util.concurrent.atomic.AtomicLong order=new java.util.concurrent.atomic.AtomicLong();
    private static final class Job implements Runnable, Comparable<Job> {
        final int priority; final long seq=order.getAndIncrement(); final Runnable run;
        Job(int priority,Runnable run){this.priority=priority;this.run=run;}
        @Override public void run(){run.run();}
        @Override public int compareTo(Job o){ return priority!=o.priority ? Integer.compare(priority,o.priority) : Long.compare(seq,o.seq); }
    }
    private void queue(int priority,Runnable run){ worker.execute(new Job(priority,run)); }
    final List<Entry> known=new ArrayList<>();
    final List<byte[]> pending=new ArrayList<>();
    volatile boolean stopped;
    private WindowManager windows;
    private Badges view;
    private Lookup lookup;
    private TextRecognizer ocr;
    private volatile boolean rapid;
    private Covers covers;
    private ImageReader input;
    private MediaProjection projection;
    private VirtualDisplay display;
    private Handler handler;
    /** Frame scaled to 1280x720 for layout and cover keys; OCR crops come from the full 1920x1080 frame. */
    private final int[] pixels=new int[1280*720];
    private int[] row;
    private long checked, lastFrame;
    private boolean foreground;
    /** Tiles of the focused row, {left, top, right, bottom} at 1920x1080. */
    private int[][] cards=new int[0][];
    private byte[][] samples=new byte[0][];
    private long stableSince;
    private boolean scanned, resting;
    private long frameTime; private int frameCount;
    private int[] shownValues=new int[0];
    /** "movie" or "tv" while HBO shows the film or series page, else null. Frame thread. */
    private String page;
    /** Titles read early on the half-visible rows above and below, keyed by the visible band of the cover. */
    private static final class Pre {
        final byte[] region; final float f0,f1; final String path; final int score;
        Pre(byte[] r,float[] f,String p,int s){region=r;f0=f[0];f1=f[1];path=p;score=s;}
    }
    private final List<Pre> pre=new ArrayList<>();
    static final int PRE_MAX=200;
    private final List<byte[]> preloading=new ArrayList<>();
    private int[] preScore=new int[0];
    private String[] preHint=new String[0];
    private boolean[] remembered=new boolean[0];
    private volatile int generation;
    /** No tile row for a while (playback, hero banner, other app): mirror nothing, look again every PROBE ms. */
    private boolean idle, probing;
    private long lastGrid;
    static final long IDLE_AFTER=3000, PROBE=600;

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent,int flags,int id) {
        if (active) return START_NOT_STICKY;
        try {
            lookup=new Lookup(this);
            covers=new Covers(new File(getFilesDir(),"covers.bin"));
            SharedPreferences old=getSharedPreferences("covers",0);
            if(!old.getAll().isEmpty()) {          // one-time move from the old XML store
                for (Map.Entry<String,?> entry:old.getAll().entrySet())
                    covers.add(Base64.decode(entry.getKey(),Base64.DEFAULT),(Integer)entry.getValue());
                old.edit().clear().commit();
            }
            for (Object[] c:covers.load()) known.add(new Entry((byte[])c[0],(Integer)c[1],Long.MAX_VALUE));
            startForeground(33,new Notification.Builder(this)
                .setSmallIcon(R.drawable.icon).setContentTitle("Lense direkt")
                .setContentText("HBO-Erkennung aktiv").build());
            windows=getSystemService(WindowManager.class);
            view=new Badges(this);
            windows.addView(view,new WindowManager.LayoutParams(-1,-1,WindowManager.LayoutParams.TYPE_PHONE,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                    | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_FULLSCREEN
                    | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                    PixelFormat.TRANSLUCENT));
            frames.start();
            handler=new Handler(frames.getLooper());
            projection=getSystemService(MediaProjectionManager.class).getMediaProjection(
                    Activity.RESULT_OK,intent.getParcelableExtra("consent"));
            projection.registerCallback(new MediaProjection.Callback(){
                @Override public void onStop(){stopSelf();}
            },ui);
            ocr=TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);
            input=ImageReader.newInstance(1920,1080,PixelFormat.RGBA_8888,2);
            display=projection.createVirtualDisplay("HBO",1920,1080,240,DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                    input.getSurface(),null,handler);
            input.setOnImageAvailableListener(this::inspect,handler);
            lastGrid=SystemClock.elapsedRealtime();
            active=true;
            queue(STARTUP,lookup::refreshCatalog);              // before any read: matching needs the catalog
            queue(STARTUP,()->{
                try{ Rapid.get(this); rapid=true; }
                catch(Throwable t){ Log.w(TAG,"RapidOCR unavailable",t); }
            });
            Log.i(TAG,"Capture started, learned covers: "+known.size()+" ("+covers.bytes()/1024+" KB)");
            ui.post(pulse);
        } catch (Exception e) {
            Log.e(TAG,"Startup",e);
            Toast.makeText(this,"Lense konnte nicht starten",Toast.LENGTH_LONG).show();
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    private final Runnable pulse=new Runnable(){
        public void run(){
            if(stopped)return;
            view.invalidate();
            ui.postDelayed(this,240);
        }
    };

    private boolean inHbo(){
        long now=System.currentTimeMillis();
        if(now-checked<500)return foreground;
        UsageEvents events=getSystemService(UsageStatsManager.class).queryEvents(checked==0?now-60000:checked-1000,now);
        checked=now;
        UsageEvents.Event event=new UsageEvents.Event();
        boolean current=foreground;
        while(events.hasNextEvent()) {
            events.getNextEvent(event);
            if(event.getEventType()==UsageEvents.Event.MOVE_TO_FOREGROUND)
                current="com.hbo.hbonow".equals(event.getPackageName());
            else if(event.getEventType()==UsageEvents.Event.MOVE_TO_BACKGROUND && "com.hbo.hbonow".equals(event.getPackageName()))
                current=false;
        }
        if(current!=foreground)Log.i(TAG,"HBO foreground: "+current);
        foreground=current;
        return current;
    }

    private void inspect(ImageReader source) {
        try(Image image=source.acquireLatestImage()) {
            long now=SystemClock.elapsedRealtime();
            if(image==null || stopped || (!probing && now-lastFrame<130))return;
            lastFrame=now;
            if(idle && !probing)return;
            if(!inHbo()){
                if(cards.length>0) reset();
                sleep();
                return;
            }
            Image.Plane plane=image.getPlanes()[0];
            int full=plane.getRowStride()/4, stride=1280;
            IntBuffer buf=plane.getBuffer().order(ByteOrder.LITTLE_ENDIAN).asIntBuffer();
            if(row==null)row=new int[1920];
            Grid.downsample(buf,full,pixels,row);
            int[][] found=Grid.locate(pixels);
            if(found.length==0){
                if(cards.length>0)reset();
                if(probing || now-lastGrid>IDLE_AFTER)sleep();
                return;
            }
            lastGrid=now;
            if(idle){ idle=probing=false; Log.i(TAG,"Tiles again, mirroring"); }
            byte[][] seen=new byte[found.length][];
            boolean same=Arrays.deepEquals(found,cards);
            for(int i=0;i<found.length;i++) {
                seen[i]=Grid.signature(pixels,stride,found[i]);
                same=same && Grid.same(seen[i],samples[i]);
            }
            if(!same) {
                page=Grid.page(pixels);
                cards=found; samples=seen; visible=seen; stableSince=now; scanned=false;
                generation++;
                known.removeIf(e->e.expires<now);
                matchPre();
            }
            // known covers show at once, also while the row is still moving; placeholders only once it rests
            render(same);
            if(same && !scanned && now-stableSince>=210) {
                scanned=true;
                for(int i=0;i<cards.length;i++) {
                    if(find(samples[i])!=null)continue;
                    byte[] sample=samples[i];
                    if(pending.stream().anyMatch(p->Grid.same(p,sample))) continue;
                    if(pending.size()>=8){ scanned=false; break; }
                    pending.add(sample);
                    Bitmap crop=Grid.crop(buf,full,cards[i]);
                    String hint=preHint[i], kind=page;
                    queue(FOCUS,()->read(crop,sample,hint,kind));
                }
                if(scanned) preloadNeighbours(buf,full,page);
            }
            frameTime+=SystemClock.elapsedRealtime()-now;
            if(++frameCount==100){ Log.i(TAG,"Frame analysis ms "+frameTime/100); frameCount=0; frameTime=0; }
        } catch (RuntimeException e) {
            if(!stopped)Log.e(TAG,"Frame",e);
        }
    }

    /** Stops the mirror (no composition, no frames) until the next probe. Runs on the frame thread. */
    private void sleep(){
        probing=false;
        display.setSurface(null);
        if(!idle){ idle=true; Log.i(TAG,"No tiles, mirror paused"); }
        handler.removeCallbacks(probe);
        handler.postDelayed(probe,PROBE);
    }

    private final Runnable probe=new Runnable(){
        public void run(){
            if(stopped || !idle)return;
            if(!inHbo()){ handler.postDelayed(this,PROBE); return; }
            probing=true;
            display.setSurface(input.getSurface());
            handler.postDelayed(()->{ if(probing && !stopped)sleep(); },1000);   // static screen: no frame came
        }
    };

    private void reset(){
        cards=new int[0][]; samples=new byte[0][]; visible=samples;
        render(false);
    }

    private static final class Entry {
        final byte[] signature;
        final int score;
        final long expires;
        Entry(byte[] sig,int value,long until){signature=sig;score=value;expires=until;}
    }

    private Entry find(byte[] sample){
        for(Entry item:known)if(Grid.same(item.signature,sample))return item;
        return null;
    }

    private void render(boolean rest){
        resting=rest;
        int[] values=new int[cards.length*3];
        int n=0;
        for(int i=0;i<cards.length;i++){
            Entry match=find(samples[i]);
            if(rest && match!=null && match.score>0 && !remembered[i]){ remembered[i]=true; remember(cards[i],match.score); }
            int score=match!=null && match.score>0 ? match.score : preScore[i]>0 ? preScore[i] : match==null && rest ? Badges.LOADING : 0;
            if(score==0)continue;
            values[n++]=cards[i][0]+10;
            values[n++]=cards[i][1]+10;
            values[n++]=score;
        }
        int[] out=Arrays.copyOf(values,n);
        if(Arrays.equals(out,shownValues))return;
        shownValues=out;
        Log.i(TAG,"Shown "+n/3+"/"+cards.length);
        ui.post(()->{if(!stopped)view.update(out);});
    }

    private volatile byte[][] visible=new byte[0][];

    /** Reads one focused cover. hint: title preloaded for this cover from a half-visible row, or null. */
    private void read(Bitmap crop,byte[] signature,String hint,String kind){
        boolean handed=false;
        try {
            if(stopped || !visible(signature)){ done(signature,0,true); return; }
            List<Matcher.Line> read=mlkit(crop);
            Matcher.Result found=lookup.match(read,kind);
            if(found.path!=null && found.year==0) resolve(signature,found,"ML Kit");
            else if(found.path!=null) ask(signature,jpeg(crop),kind,found);              // namesake: Gemini picks the version
            else if(hint!=null) resolve(signature,new Matcher.Result(hint,"preload",hintYear(hint)),"preload");       // full cover unreadable, half cover was clear
            else if(rapid && lookup.hasCatalog()) {
                // second opinion only where ML Kit gave no catalog title (about 1.6 s per tile on the stick)
                handed=true;
                queue(SECOND,()->second(crop,signature,kind));
            }
            else if(!lookup.hasCatalog() && !read.isEmpty()) net.execute(()->done(signature,lookup.guess(read),true));
            else ask(signature,jpeg(crop),kind,null);
        } catch(Exception e){
            Log.w(TAG,"OCR failed: "+e.getClass().getSimpleName());
            done(signature,0,true);
        } finally {
            if(!handed)crop.recycle();
        }
    }

    private void second(Bitmap crop,byte[] signature,String kind){
        try {
            if(stopped || !visible(signature)){ done(signature,0,true); return; }
            Matcher.Result again=lookup.match(rapid(crop),kind);
            Log.i(TAG,"RapidOCR "+(again.path!=null?"hit":again.reason));
            if(again.path!=null && again.year==0) resolve(signature,again,"RapidOCR");
            else ask(signature,jpeg(crop),kind,again.path!=null?again:null);
        } catch(Exception e){
            Log.w(TAG,"RapidOCR failed: "+e.getClass().getSimpleName());
            done(signature,0,true);
        } finally {
            crop.recycle();
        }
    }

    /** Cover as JPEG for Gemini, made before the bitmap is recycled. */
    private static byte[] jpeg(Bitmap crop){
        java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();
        crop.compress(Bitmap.CompressFormat.JPEG,85,out);
        return out.toByteArray();
    }

    /**
     * Third stage, only where OCR found no single catalog title: Gemini names the film. fallback: the namesake
     * guess shown (with its year) if Gemini cannot help. Without a Gemini key it is used directly.
     */
    private void ask(byte[] signature,byte[] jpeg,String kind,Matcher.Result fallback){
        if(!lookup.hasVision()){
            if(fallback!=null) resolve(signature,fallback,"namesake guess"); else done(signature,0,false);
            return;
        }
        net.execute(()->{
            if(stopped || !visible(signature)){ done(signature,0,true); return; }   // scrolled away: keep the quota
            Matcher.Result named=lookup.vision(jpeg,kind);
            if(named!=null && named.path!=null){
                int score=0;
                try{ score=lookup.rate(named.path); }catch(Exception e){ Log.w(TAG,"Rating failed: "+e.getClass().getSimpleName()); }
                Log.i(TAG,"Tile "+named.path+" rating "+score+" via Gemini");
                done(signature,score,score>0);          // no IMDb rating yet: ask Gemini again in 6 h, not in 10 min
            }
            else if(fallback!=null) resolve(signature,fallback,"namesake guess");
            else if(named!=null) settled(signature);                         // Gemini answered: not an HBO title
            else done(signature,0,false);                                     // no key, cap, network: later again
        });
    }

    /** No rating for this cover, for good: remembered so it is neither read nor sent to Gemini again. */
    private void settled(byte[] signature){
        handler.post(()->{
            pending.remove(signature);
            if(stopped)return;
            try{ covers.add(signature,0); }catch(IOException e){ Log.w(TAG,"Cover not saved",e); }
            known.add(new Entry(signature,0,Long.MAX_VALUE));
            if(visible(signature))render(resting);
        });
    }

    /** Rating for a found title, on the network pool so the next cover can be read meanwhile. */
    private void resolve(byte[] signature,Matcher.Result found,String how){
        net.execute(()->{
            int score=0;
            try{ score=lookup.rate(found.path); }catch(Exception e){ Log.w(TAG,"Rating failed: "+e.getClass().getSimpleName()); }
            Log.i(TAG,"Tile "+found.path+" rating "+score+(found.year>0?" guessed "+found.year:"")+" via "+how);
            done(signature,Badges.value(score,found.year),true);
        });
    }

    /** Year of a preloaded guess (kept in pre with its rating). */
    private int hintYear(String path){
        for(int k=pre.size()-1;k>=0;k--) if(path.equals(pre.get(k).path)) return Badges.year(pre.get(k).score);
        return 0;
    }

    /** titled: a catalog title was found or the read failed; else the cover has no readable catalog title. */
    private void done(byte[] signature,int result,boolean titled){
        long retry=titled||!lookup.hasCatalog() ? 600000 : 6*3600000L;   // no catalog title: reading again gives the same text
        handler.post(()->{
            pending.remove(signature);
            if(stopped)return;
            if(result>0){
                try{ covers.add(signature,result); }catch(IOException e){ Log.w(TAG,"Cover not saved",e); }
                known.add(new Entry(signature,result,Long.MAX_VALUE));
            }else if(visible(signature)) known.add(new Entry(signature,0,SystemClock.elapsedRealtime()+retry));
            if(visible(signature))render(resting);
        });
    }

    /** Queues ML Kit reads of the half-visible rows below and above, behind the focused row. Frame thread. */
    private void preloadNeighbours(IntBuffer buf,int full,String kind){
        for(int side:new int[]{1,-1}){
            int[][] next=Grid.neighbours(pixels,cards,side);
            if(next==null)continue;
            for(int[] box:next){
                float[] f=Grid.visibleRange(box);
                byte[] region=Grid.region(pixels,1280,box,f[0],f[1]);
                if(Grid.flat(region))continue;                      // too plain to recognise the cover later
                if(preFind(region,f)!=null || preloading.stream().anyMatch(r->Grid.same(r,region)))continue;
                preloading.add(region);
                Bitmap crop=Grid.crop(buf,full,Grid.clip(box));
                int gen=generation;
                queue(PRELOAD,()->preload(crop,region,f,gen,kind));
            }
        }
    }

    private void preload(Bitmap crop,byte[] region,float[] f,int gen,String kind){
        try {
            if(stopped || gen!=generation)return;                    // the user moved on
            Matcher.Result found=lookup.match(mlkit(crop),kind);
            if(found.path==null)return;
            String path=found.path; int year=found.year;
            net.execute(()->{
                int score=0;
                try{ score=lookup.rate(path); }catch(Exception e){ Log.w(TAG,"Rating failed: "+e.getClass().getSimpleName()); }
                int result=Badges.value(score,year);
                Log.i(TAG,"Preloaded "+path+" rating "+score+(year>0?" guessed "+year:""));
                handler.post(()->{
                    if(stopped)return;
                    pre.add(new Pre(region,f,path,result));
                    while(pre.size()>PRE_MAX)pre.remove(0);
                    matchPre();
                    render(resting);
                });
            });
        } catch(Exception e){
            Log.w(TAG,"Preload failed: "+e.getClass().getSimpleName());
        } finally {
            crop.recycle();
            handler.post(()->preloading.remove(region));
        }
    }

    /** A rated focused cover will be half visible above or below once the user moves on: keep both bands. */
    private void remember(int[] box,int score){
        int h=box[3]-box[1];
        for(int shift:new int[]{h+Grid.GAP_BELOW,-(h+Grid.GAP_ABOVE)}){
            float[] f=Grid.visibleRange(new int[]{box[0],box[1]+shift,box[2],box[3]+shift});
            if(f[1]-f[0]<0.2f)continue;
            byte[] region=Grid.region(pixels,1280,box,f[0],f[1]);
            if(Grid.flat(region) || preFind(region,f)!=null)continue;
            pre.add(new Pre(region,f,null,score));
        }
        while(pre.size()>PRE_MAX)pre.remove(0);
    }

    private Pre preFind(byte[] region,float[] f){
        for(int k=pre.size()-1;k>=0;k--){
            Pre p=pre.get(k);
            if(Math.abs(p.f0-f[0])<0.01f && Math.abs(p.f1-f[1])<0.01f && Grid.same(p.region,region))return p;
        }
        return null;
    }

    /** Which focused covers were already read on a half-visible row (compares the same band). Frame thread. */
    private void matchPre(){
        preScore=new int[cards.length];
        preHint=new String[cards.length];
        remembered=new boolean[cards.length];
        if(pre.isEmpty())return;
        for(int i=0;i<cards.length;i++){
            Map<String,byte[]> bands=new HashMap<>();
            for(int k=pre.size()-1;k>=0;k--){
                Pre p=pre.get(k);
                int[] box=cards[i];
                byte[] band=bands.computeIfAbsent(p.f0+":"+p.f1,key->Grid.region(pixels,1280,box,p.f0,p.f1));
                if(Grid.same(p.region,band)){ preScore[i]=p.score; preHint[i]=p.path; break; }
            }
        }
    }

    private List<Matcher.Line> mlkit(Bitmap crop) throws Exception {
        Text text=Tasks.await(ocr.process(InputImage.fromBitmap(crop,0)),15,TimeUnit.SECONDS);
        List<Matcher.Line> read=new ArrayList<>();
        for(Text.TextBlock block:text.getTextBlocks())for(Text.Line line:block.getLines()){
            Rect box=line.getBoundingBox();
            if(box!=null)read.add(new Matcher.Line(line.getText(),box.top,box.left,box.height()));
        }
        return read;
    }

    private List<Matcher.Line> rapid(Bitmap crop){
        com.benjaminwan.ocrlibrary.OcrResult res=Rapid.detect(this,crop);
        List<Matcher.Line> read=new ArrayList<>();
        for(com.benjaminwan.ocrlibrary.TextBlock b:res.getTextBlocks()){
            int x0=Integer.MAX_VALUE,y0=Integer.MAX_VALUE,y1=0;
            for(com.benjaminwan.ocrlibrary.Point p:b.getBoxPoint()){ x0=Math.min(x0,p.getX()); y0=Math.min(y0,p.getY()); y1=Math.max(y1,p.getY()); }
            read.add(new Matcher.Line(b.getText(),y0,x0,y1-y0));
        }
        return read;
    }

    private boolean visible(byte[] signature){
        for(byte[] sample:visible)if(Grid.same(signature,sample))return true;
        return false;
    }

    @Override public void onDestroy(){
        stopped=true; active=false;
        ui.removeCallbacks(pulse);
        if(handler!=null)handler.removeCallbacks(probe);
        if(input!=null)input.setOnImageAvailableListener(null,null);
        if(display!=null)display.release();
        if(input!=null)input.close();
        if(projection!=null)projection.stop();
        frames.quitSafely();
        worker.shutdownNow(); net.shutdownNow();
        if(ocr!=null)ocr.close();
        if(view!=null && view.isAttachedToWindow())windows.removeViewImmediate(view);
        super.onDestroy();
    }
}
