package dev.riichistyle.manager;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.file.*;
import java.util.Arrays;

/** Host-only. Large, ignorable protobuf fields exercise file size, not network complexity. */
public final class LargeModelTest {
    private static final int MIB = 1024*1024;
    private static void check(boolean ok) { if (!ok) throw new AssertionError(); }
    private static void varint(RandomAccessFile out, int n) throws IOException {
        while (n >= 128) { out.write((n & 127) | 128); n >>>= 7; }
        out.write(n);
    }
    private static Path padded(Path root, Path graph, int amount) throws IOException {
        Path path = Files.createTempFile(root, "graph-", ".onnx");
        try (RandomAccessFile out = new RandomAccessFile(path.toFile(), "rw")) {
            out.write(Files.readAllBytes(graph));
            varint(out, (1000 << 3) | 2);
            varint(out, amount);
            out.setLength(out.getFilePointer()+amount);
        }
        return path;
    }
    private static void checkMapping(Path path) throws Exception {
        try (FileInputStream in = new FileInputStream(path.toFile())) {
            ByteBuffer buffer = PolicyStore.checkedGraph(in.getChannel());
            check(buffer.isReadOnly() && buffer.isDirect() && buffer.position()==0);
            check(buffer.remaining()==Files.size(path));
        }
    }
    private static void checkDomain(String domain, boolean accept) throws Exception {
        byte[] value=domain.getBytes("US-ASCII");
        ByteBuffer b=ByteBuffer.allocateDirect(6+value.length);
        b.put(new byte[]{58,0,66,(byte)(2+value.length),10,(byte)value.length});
        b.put(value);b.flip();
        try { new PolicyStore.Proto(b).scan(PolicyStore.Proto.MODEL,b.limit(),0);check(accept); }
        catch (IOException e) { if (accept) throw e; }
        check(b.position()==0);
    }
    public static void main(String[] args) throws Exception {
        Path fixtures=Paths.get(args[0]), outputs=Paths.get(args[1]);
        Path root=Files.createTempDirectory(outputs,"large-");
        check(PolicyStore.MAX==300*MIB && Runtime.getRuntime().maxMemory()<64L*MIB);
        checkDomain("",true);checkDomain("ai.onnx",true);checkDomain("ai.onnX",false);
        Path akagi=outputs.resolve("akagi3p.onnx"), mortal=fixtures.resolve("mortal-sanma-bool.onnx");
        float[] input=new float[37*27];input[0]=1;
        float[] baseline=PolicyStore.predict(akagi.toFile(),3,input);
        Path big=padded(root,akagi,64*MIB);checkMapping(big);
        File slot=root.resolve("akagi.policy").toFile();
        PolicyStore.replace(slot,3,Files.newInputStream(big));
        check(slot.length()==Files.size(big) && Arrays.equals(baseline,PolicyStore.predict(slot,3,input)));
        try { PolicyStore.replace(slot,4,Files.newInputStream(big));throw new AssertionError(); }
        catch (IOException expected) { }
        Path weights=Files.createTempFile(root,"weights-",".bin");
        try(RandomAccessFile file=new RandomAccessFile(weights.toFile(),"rw")) {
            file.write(1);file.setLength(32L*MIB+1);
        }
        try { PolicyStore.replace(slot,3,Files.newInputStream(weights));throw new AssertionError(); }
        catch (ImportTrace.Limit expected) { }
        check(Arrays.equals(baseline,PolicyStore.predict(slot,3,input)));
        Replay frame=ResponseTest.city("sanma",0,true).get(0);
        String expected=MortalReview.predict(mortal.toFile(),frame).toString();
        Path bigMortal=padded(root,mortal,129*MIB);checkMapping(bigMortal);
        MortalReview.install(root.toFile(),Files.newInputStream(bigMortal),frame);
        File saved=MortalReview.slot(root.toFile(),3);
        check(saved.length()==Files.size(bigMortal));
        try(RandomAccessFile file=new RandomAccessFile(bigMortal.toFile(),"rw")) {
            file.setLength(file.length()-1);
        }
        try { MortalReview.install(root.toFile(),Files.newInputStream(bigMortal),frame);throw new AssertionError(); }
        catch (IOException truncated) { check(truncated.getMessage().contains("截断")); }
        check(expected.equals(MortalReview.predict(saved,frame).toString()));
        Path boundary=Files.createTempFile(root,"limit-",".onnx");
        try(RandomAccessFile file=new RandomAccessFile(boundary.toFile(),"rw")) {
            file.write(new byte[]{58,0});varint(file,(1000<<3)|2);varint(file,PolicyStore.MAX-9);
            check(file.getFilePointer()==9);file.setLength(PolicyStore.MAX);
            checkMapping(boundary);
            file.setLength(PolicyStore.MAX+1L);
            try { checkMapping(boundary);throw new AssertionError(); }
            catch(ImportTrace.Limit tooLarge) { }
        }
        try (DirectoryStream<Path> staging=Files.newDirectoryStream(root,"policy-*.tmp")) {
            check(!staging.iterator().hasNext());
        }
        System.out.println("LargeModelTest OK (heap <64 MiB, Akagi +64 MiB, Mortal +129 MiB, 300 MiB scan, overflow, rollback)");
    }
}
