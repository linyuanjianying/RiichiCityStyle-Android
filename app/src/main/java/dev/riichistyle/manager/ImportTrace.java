package dev.riichistyle.manager;

import java.io.*;
import java.util.Locale;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

/** Only allow-listed values cross the diagnostic boundary. Timings use a monotonic clock. */
final class ImportTrace {
    enum Engine { AKAGI, MORTAL }
    enum Format { UNKNOWN, ONNX, SAFETENSORS, PTH }
    enum Stage { OPEN, COPY, VALIDATE, INFER, SAVE, DONE }
    interface Sink { void emit(String code, boolean error); }
    interface Task { void run(ImportTrace trace) throws Exception; }
    private static final AtomicInteger counter=new AtomicInteger(new java.util.Random().nextInt());
    private final long start=System.nanoTime();
    private final String id;
    private final Sink sink;
    private Stage stage=Stage.OPEN;
    private Format format=Format.UNKNOWN;

    private ImportTrace(Engine engine,int players,Sink sink){
        if(players!=3 && players!=4)throw new IllegalArgumentException("人数错误");
        this.sink=sink;
        id=String.format(Locale.ROOT,"#%08X %s %dP ",counter.incrementAndGet(),engine,players);
    }
    static void track(Engine engine,int players,Sink sink,Task task)throws Exception{
        ImportTrace trace=new ImportTrace(engine,players,sink);
        trace.step(Stage.OPEN);
        try{
            task.run(trace);
            trace.step(Stage.DONE);
        }catch(Exception|LinkageError|OutOfMemoryError ex){
            trace.log(trace.reason(ex));
            throw ex;
        }
    }
    void format(Format value){format=value;}
    void step(Stage value){stage=value;log(null);}
    private void log(String error){
        long elapsed=Math.max(0,Math.min(999999999L,(System.nanoTime()-start)/1000000L));
        try{sink.emit("IMPORT "+id+format+" "+stage+" "+elapsed+"MS"+(error==null?"":" "+error),error!=null);}
        catch(RuntimeException ignored){} // Diagnostics must never invalidate a successful replacement.
    }
    // Own the stream. Both the provider and the temporary file must close before validation.
    static File stage(InputStream source, File directory, int limit, ImportTrace trace) throws IOException {
        File temp = null;
        try (InputStream input = source) {
            if (input == null) throw new FileNotFoundException("无法打开模型");
            if (trace != null) trace.step(Stage.COPY);
            temp = File.createTempFile("policy-", ".tmp", directory);
            try (FileOutputStream out = new FileOutputStream(temp)) {
                byte[] buffer = new byte[32768];
                int total = 0;
                for (int n; (n=input.read(buffer))!=-1;) {
                    if (n==0) throw new IOException("读取中断");
                    if ((total+=n)>limit) throw new Limit("模型上限为 "+(limit/1048576)+" MiB");
                    out.write(buffer,0,n);
                }
                out.getFD().sync();
            }
            return temp;
        } catch (IOException | RuntimeException | Error failure) {
            if (temp!=null) temp.delete();
            throw failure;
        }
    }
    static final class Limit extends IOException {
        Limit(String message){super(message);}
    }
    private String reason(Throwable ex){
        if(ex instanceof Limit)return "LIMIT";
        if(ex instanceof SecurityException)return "ACCESS";
        if(ex instanceof FileNotFoundException)return "MISSING";
        if(ex instanceof OutOfMemoryError)return "MEMORY";
        if(ex instanceof TimeoutException)return "TIMEOUT";
        if(ex instanceof LinkageError || ex.getCause() instanceof LinkageError)return "RUNTIME";
        if(ex instanceof EOFException)return "TRUNCATED";
        if(stage==Stage.VALIDATE)return "FORMAT";
        if(stage==Stage.INFER)return "INFERENCE";
        return ex instanceof IOException?"IO":"OTHER";
    }
}
