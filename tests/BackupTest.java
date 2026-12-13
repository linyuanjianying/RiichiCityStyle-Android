package dev.riichistyle.manager;
import java.io.*;
import java.nio.file.*;
import java.util.Arrays;
public class BackupTest {
    static int passed;
    static void check(boolean ok) { if(!ok) throw new AssertionError(); passed++; }
    interface Action { void run() throws IOException; }
    static void fails(Action a) throws Exception {
        try { a.run(); throw new AssertionError(); } catch(IOException ok) { passed++; }
    }
    static ByteArrayInputStream sample() { return new ByteArrayInputStream(new byte[]{97,98,99}); }
    public static void main(String[] args) throws Exception {
        BackupStore s=new BackupStore(Files.createTempDirectory(Paths.get(args[0]),"data-"));
        BackupStore.Fingerprint fp=BackupStore.inspect(sample(),null);
        check(fp.sha.equals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"));
        fails(() -> BackupStore.inspect(new ByteArrayInputStream(new byte[0]),null));
        BackupStore.Entry e=s.save(sample(),"a","样本","v1",fp);
        check(s.list().size()==1 && e.name.equals("样本"));
        check(s.save(sample(),"a","样本","v1",fp).dir.equals(e.dir));
        check(!s.save(sample(),"b","样本","v1",fp).dir.equals(e.dir));
        fails(() -> s.save(new ByteArrayInputStream(new byte[]{2}),"a","test","v1",fp));
        check(s.list().size()==2);
        ByteArrayOutputStream target=new ByteArrayOutputStream();
        BackupStore.restore(e,"out",() -> target);
        check(Arrays.equals(target.toByteArray(),new byte[]{97,98,99}));
        fails(() -> BackupStore.restore(e,"a",() -> { throw new AssertionError(); }));
        Files.write(e.data(),new byte[]{1,2,3});
        fails(() -> BackupStore.restore(e,"out",() -> { throw new AssertionError(); }));
        check(!s.save(sample(),"a","样本","v1",fp).dir.equals(e.dir));
        byte[] large=new byte[512009]; new java.util.Random(2).nextBytes(large);
        BackupStore.Entry newer=s.save(new ByteArrayInputStream(large),"a","样本","v2",BackupStore.inspect(new ByteArrayInputStream(large),null));
        target.reset(); BackupStore.restore(newer,"copy",() -> target);
        check(Arrays.equals(target.toByteArray(),large) && s.list().size()==4);
        System.out.println("Backup checks passed: "+passed);
    }
}
