package studio.shici;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.*;
import android.util.Base64;
import com.sdksuite.omnidriver.OmniConnection;
import com.sdksuite.omnidriver.OmniDriver;
import com.sdksuite.omnidriver.aidl.printer.Align;
import com.sdksuite.omnidriver.api.Error;
import com.sdksuite.omnidriver.api.OnPrintListener;
import com.sdksuite.omnidriver.api.PrinterException;
import java.io.ByteArrayOutputStream;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.Supplier;

/** Built-in 58 mm printer of the LANDI M20, driven through the OmniDriver service. */
final class Printer {
    interface Page { void message(String fn,String text); }

    private static final int WIDTH=384,MAX_HEIGHT=1300;
    /** Service version that the bundled SDK, OmniDriver 0.10.1, asks for. */
    private static final int[] SERVICE={1,4,0};
    /** OmniDriver.me() is shared by the process, so only its latest user may shut it down. */
    private static Printer owner;

    private final Page page;
    private final OmniDriver driver;
    private final Supplier<com.sdksuite.omnidriver.api.Printer> devices;
    private final ExecutorService jobs=Executors.newSingleThreadExecutor();
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final AtomicBoolean printing=new AtomicBoolean(false);
    private volatile boolean ready,closed;
    private volatile long connectingSince;

    private final OmniConnection link=new OmniConnection(){
        @Override public void onConnected(){ready=true;connectingSince=0;check();}
        @Override public void onDisconnected(int error){
            ready=false;connectingSince=0;
            page.message("printerState","未连接联迪打印服务 · "+error);
        }
    };

    Printer(Page page,Context context){
        this.page=page;
        driver=OmniDriver.me(context.getApplicationContext());
        devices=()->driver.getPrinter(new Bundle());
        owner=this;
    }
    /** For tests: an already connected device. */
    Printer(Page page,Supplier<com.sdksuite.omnidriver.api.Printer> devices){
        this.page=page;this.devices=devices;driver=null;ready=true;
    }

    /** init() is asynchronous, and the app has to call it again after a disconnect. */
    void connect(){
        long now=SystemClock.elapsedRealtime();
        if(ready||driver==null||connectingSince!=0&&now-connectingSince<5000)return;
        connectingSince=now;
        try{driver.init(link);}
        catch(RuntimeException e){connectingSince=0;}
    }
    void close(){
        closed=true;
        // A card that is already printing keeps its connection until the driver reports back.
        if(!printing.get())release();
    }
    private void release(){
        jobs.shutdown();handler.removeCallbacksAndMessages(null);
        if(driver!=null&&owner==this){
            owner=null;ready=false;
            try{driver.destroy();}catch(RuntimeException ignored){}
        }
    }

    /** Null when the printer can take a job. */
    static String issue(int state){
        switch(state){
            case Error.PRINTER_NONE:
            case Error.PRINTER_PAPER_ENDING:return null; // low on paper, but still prints
            case Error.PRINTER_PAPER_END:return "缺纸，请装入 58 mm 热敏卷纸";
            case Error.PRINTER_OPEN_COVER:
            case Error.PRINTER_LIFT_HEAD:return "请合上纸仓盖";
            case Error.PRINTER_OVER_HEAT:return "打印头过热，请稍候";
            case Error.PRINTER_LOW_TEMP:return "打印头温度过低，请稍候";
            case 153: // PRINTER_BATTERY_ERR, not named in SDK 0.10.1
            case Error.PRINTER_LOW_VOL:return "电量不足，请充电后再打印";
            case Error.PRINTER_BUSY:return "打印机正忙，请稍候";
            case Error.PRINTER_PAPER_JAM:return "卡纸，请检查纸仓";
            case Error.PRINTER_NO_BM:return "未检测到黑标，请在系统打印设置中关闭标签模式";
            case 25605: // ERROR_UNSUPPORTED, not named in SDK 0.10.1
            case Error.PRINTER_NO_PRINTER:return "未检测到内置打印机（M20SE 不带打印机）";
            case Error.PRINTER_COM_ERR:
            case Error.PRINTER_COMM_TIMEOUT:return "打印机通信异常";
            default:return "打印机暂不可用 · "+state;
        }
    }
    private static String issue(RuntimeException e){
        if(e instanceof PrinterException){
            String known=issue(((PrinterException)e).getError());
            if(known!=null)return known;
        }
        return "无法使用打印机，请先检查出纸情况";
    }
    private static void closeQuietly(com.sdksuite.omnidriver.api.Printer device){
        if(device!=null)try{device.closeDevice();}catch(RuntimeException ignored){}
    }
    /** Runs on the job thread. The device must be open before its status can be read. */
    private String status(){
        if(!ready)return "未连接联迪打印服务";
        com.sdksuite.omnidriver.api.Printer device=null;
        try{
            device=devices.get();
            device.openDevice(0);
            return issue(device.getStatus());
        }catch(RuntimeException e){return issue(e);}
        finally{closeQuietly(device);}
    }

    static boolean outdated(String version){
        String[] parts=version.replaceFirst("^[^0-9]*","").split("[^0-9]+");
        for(int i=0;i<SERVICE.length;i++){
            if(i>=parts.length||parts[i].isEmpty())return i>0&&SERVICE[i]>0;
            int diff=Integer.compare(Integer.parseInt(parts[i]),SERVICE[i]);
            if(diff!=0)return diff<0;
        }
        return false;
    }

    void info(){
        if(closed)return;
        jobs.execute(()->{
            StringBuilder text=new StringBuilder(Build.MANUFACTURER+" "+Build.MODEL+" · Android "+Build.VERSION.RELEASE);
            if(ready&&driver!=null)try{
                String version=driver.getVersion();
                text.append("\n打印服务 "+version);
                if(outdated(version))text.append("，低于所需的 1.4.0，请升级系统固件");
            }catch(RuntimeException ignored){}
            String problem=printing.get()?"正在打印":status();
            text.append("\n"+(problem==null?"打印机已就绪":problem));
            text.append("\nM20 用 58 mm 热敏卷纸，最大卷径 40 mm。");
            text.append("\n若出纸不对，请在系统设置的打印机中确认没有选标签模式。");
            page.message("deviceInfo",text.toString());
        });
    }
    void check(){
        if(closed)return;
        jobs.execute(()->{
            if(printing.get())return; // reading the status would close the device under the job
            String problem=status();
            page.message("printerState",problem==null?"内置打印机已就绪 · 58 mm 票据":problem);
        });
    }

    void submit(String encoded){
        if(closed||!printing.compareAndSet(false,true))return;
        jobs.execute(()->{
            com.sdksuite.omnidriver.api.Printer device=null;
            try{
                byte[] image=page(encoded);
                if(!ready){connect();finish(null,"未连接联迪打印服务，请稍后再试");return;}
                device=devices.get();
                device.openDevice(0);
                String problem=issue(device.getStatus());
                if(problem==null&&device.getValidWidth()<WIDTH)problem="打印宽度不足，需要 58 mm 票据纸";
                if(problem!=null){finish(device,problem);return;}
                device.setGray(3); // default density, in case another app changed it
                device.addImage(image,Align.LEFT,0);
                device.feedLine(3); // no cutter: bring the card past the tear bar
                final com.sdksuite.omnidriver.api.Printer active=device;
                final AtomicBoolean done=new AtomicBoolean(false);
                Consumer end=msg->{if(done.compareAndSet(false,true))later(active,msg);};
                device.startPrint(new OnPrintListener(){
                    @Override public void onSuccess(){end.accept("打印完成，请沿虚线往后折");}
                    @Override public void onFail(int error){
                        String why=issue(error);
                        end.accept(why==null?"打印失败，请检查纸仓":why);
                    }
                });
                handler.postDelayed(()->end.accept("已提交，未收到完成回执，请先检查出纸"),15000);
            }catch(IllegalArgumentException e){finish(device,"词卡图片无效，请重新生成");}
            catch(RuntimeException e){finish(device,issue(e));}
        });
    }
    private interface Consumer { void accept(String message); }
    /** Driver callbacks arrive on its own thread; the device is only touched on ours. */
    private void later(com.sdksuite.omnidriver.api.Printer device,String message){
        jobs.execute(()->finish(device,message));
    }
    private void finish(com.sdksuite.omnidriver.api.Printer device,String message){
        closeQuietly(device);
        printing.set(false);
        page.message("printFeedback",message);
        if(closed)release();
    }

    /** The driver wants an encoded image whose height is a multiple of 8. */
    private static byte[] page(String encoded){
        if(encoded.length()>650000)throw new IllegalArgumentException();
        byte[] bytes=Base64.decode(encoded,Base64.DEFAULT);
        Bitmap card=BitmapFactory.decodeByteArray(bytes,0,bytes.length);
        if(card==null||card.getWidth()!=WIDTH||card.getHeight()>MAX_HEIGHT)throw new IllegalArgumentException();
        Bitmap sheet=Bitmap.createBitmap(WIDTH,(card.getHeight()+7)/8*8,Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(sheet);
        canvas.drawColor(Color.WHITE);canvas.drawBitmap(card,0,0,null);
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        sheet.compress(Bitmap.CompressFormat.PNG,100,out);
        card.recycle();sheet.recycle();
        return out.toByteArray();
    }
}
