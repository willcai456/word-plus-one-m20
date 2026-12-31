package studio.shici;

import static org.junit.Assert.*;

import android.graphics.*;
import android.util.Base64;
import com.sdksuite.omnidriver.api.OnPrintListener;
import com.sdksuite.omnidriver.api.PrinterException;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Proxy;
import java.util.*;
import java.util.concurrent.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=33,manifest=Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class PrinterTest {
    private final List<String> calls=Collections.synchronizedList(new ArrayList<>());
    private final BlockingQueue<String> messages=new LinkedBlockingQueue<>();
    private final BlockingQueue<OnPrintListener> started=new LinkedBlockingQueue<>();
    private volatile int state,width=384;
    private volatile RuntimeException failure;
    private volatile Bitmap printed;
    private final Printer printer=new Printer((fn,text)->messages.add(fn+":"+text),this::device);

    private com.sdksuite.omnidriver.api.Printer device(){
        Class<?> api=com.sdksuite.omnidriver.api.Printer.class;
        return (com.sdksuite.omnidriver.api.Printer)Proxy.newProxyInstance(api.getClassLoader(),new Class<?>[]{api},(p,m,a)->{
            switch(m.getName()){
                case "getStatus":calls.add("getStatus");return state;
                case "getValidWidth":return width;
                case "addImage":
                    byte[] data=(byte[])a[0];
                    printed=BitmapFactory.decodeByteArray(data,0,data.length);
                    calls.add("addImage "+a[1]+" "+a[2]);return null;
                case "startPrint":
                    if(failure!=null)throw failure;
                    calls.add("startPrint");started.add((OnPrintListener)a[0]);return null;
                default:calls.add(m.getName()+(a==null?"":" "+a[0]));return null;
            }
        });
    }
    private static String png(int w,int h){
        Bitmap b=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);b.eraseColor(Color.BLACK);
        ByteArrayOutputStream out=new ByteArrayOutputStream();b.compress(Bitmap.CompressFormat.PNG,100,out);
        return Base64.encodeToString(out.toByteArray(),Base64.NO_WRAP);
    }
    private String message()throws Exception{return messages.poll(5,TimeUnit.SECONDS);}
    @After public void close(){printer.close();}

    @Test public void printsOneImagePaddedToEightRows()throws Exception{
        printer.submit(png(384,501));
        started.poll(5,TimeUnit.SECONDS).onSuccess();
        assertEquals("printFeedback:打印完成，请沿虚线往后折",message());
        assertEquals(Arrays.asList("openDevice 0","getStatus","setGray 3","addImage 0 0","feedLine 3","startPrint","closeDevice"),calls);
        assertEquals(384,printed.getWidth());assertEquals(504,printed.getHeight());
        assertEquals(Color.BLACK,printed.getPixel(0,500));assertEquals(Color.WHITE,printed.getPixel(0,501));
    }
    @Test public void statusCheckLeavesARunningJobAlone()throws Exception{
        printer.submit(png(384,400));
        OnPrintListener job=started.poll(5,TimeUnit.SECONDS);
        printer.check();printer.submit(png(384,400));
        job.onFail(240);job.onSuccess();
        assertEquals("printFeedback:缺纸，请装入 58 mm 热敏卷纸",message());
        assertNull(messages.poll(300,TimeUnit.MILLISECONDS));
        assertEquals(1,Collections.frequency(calls,"startPrint"));
        assertEquals(1,Collections.frequency(calls,"closeDevice"));
        printer.submit(png(384,400));
        assertNotNull(started.poll(5,TimeUnit.SECONDS));
    }
    @Test public void reportsProblemsWithoutPrinting()throws Exception{
        state=177;printer.submit(png(384,400));
        assertEquals("printFeedback:请合上纸仓盖",message());
        state=0;width=300;printer.submit(png(384,400));
        assertTrue(message().contains("打印宽度不足"));
        width=384;printer.submit(png(288,400));
        assertTrue(message().contains("图片无效"));
        failure=new PrinterException("hot",243);printer.submit(png(384,400));
        assertEquals("printFeedback:打印头过热，请稍候",message());
        assertFalse(calls.contains("startPrint"));
        assertEquals(Collections.frequency(calls,"openDevice 0"),Collections.frequency(calls,"closeDevice"));
    }
    @Test public void lowPaperStillPrints(){assertNull(Printer.issue(244));assertNotNull(Printer.issue(240));}
    @Test public void comparesServiceVersions(){
        for(String old:new String[]{"0.3.3","1.3.9","v1.0.3+250101","1"})assertTrue(old,Printer.outdated(old));
        for(String fine:new String[]{"1.4.0","1.4","1.7.1","v1.10.0+261019","2"})assertFalse(fine,Printer.outdated(fine));
        assertFalse(Printer.outdated("unknown"));
    }
    @Test public void closingWaitsForTheRunningJob()throws Exception{
        printer.submit(png(384,400));
        OnPrintListener job=started.poll(5,TimeUnit.SECONDS);
        printer.close();
        assertFalse(calls.contains("closeDevice"));
        job.onSuccess();
        assertNotNull(message());assertTrue(calls.contains("closeDevice"));
    }
}
