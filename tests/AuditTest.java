package dev.riichistyle.manager;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.zip.ZipInputStream;

public final class AuditTest {
    private static void expect(boolean ok) {
        if (!ok) throw new AssertionError();
    }
    private static String entry(ZipInputStream zip, String name) throws IOException {
        expect(name.equals(zip.getNextEntry().getName()));
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] data = new byte[64];
        int n;
        while ((n = zip.read(data)) != -1) bytes.write(data, 0, n);
        return new String(bytes.toByteArray(), StandardCharsets.UTF_8);
    }
    public static void main(String[] args) throws Exception {
        String rows = AuditLog.add("", 59999, "MANAGER", "OPEN", false);
        rows = AuditLog.add(rows, 60000, "STUDY", "IMPORT_FAILED", true);
        rows = AuditLog.add(rows, 120000, "UPDATE", "CHECK_FAILED", true);
        rows = AuditLog.add(rows, 180000, "PORTRAIT", "IMPORT_OK", false);
        expect(rows.split("\n").length == 4);
        for (String bad : Arrays.asList(null, "", "text", "USER_123", "FILE/NAME", "OPEN\nTOKEN", "_CODE", "NAME__A", "A_",
                "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA")) {
            expect(rows.equals(AuditLog.add(rows, 0, "UPDATE", bad, true)));
        }
        expect(rows.equals(AuditLog.add(rows, 0, "OTHER", "OPEN", true)));
        String shown = AuditLog.filter(rows, "STUDY", true, " import ");
        expect(shown.equals("1970-01-01T00:01:00Z STUDY ERROR IMPORT_FAILED\n"));
        expect(AuditLog.filter(rows, "", true, "").split("\n").length == 2);
        expect(AuditLog.filter(rows, "", false, "00:00:00Z").contains("MANAGER OK OPEN"));
        expect(AuditLog.filter(rows, "PORTRAIT", true, "").isEmpty());
        expect(AuditLog.filter("malformed /path\n" + rows, "", false, "path").isEmpty());
        String summary = "管理器 · Android API 26\n";
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(AuditLog.archive(summary, shown)))) {
            expect(entry(zip, "summary.txt").equals(summary));
            expect(entry(zip, "events.txt").equals(shown));
            expect(zip.getNextEntry() == null);
        }
        String[] log={rows};
        ImportTrace.Sink sink=(code,error)->log[0]=AuditLog.add(log[0],240000,"STUDY",code,error);
        try {
            ImportTrace.track(ImportTrace.Engine.MORTAL,3,sink,trace->{
                trace.step(ImportTrace.Stage.COPY);
                trace.format(ImportTrace.Format.PTH);
                trace.step(ImportTrace.Stage.VALIDATE);
                throw new EOFException("/private/user/model.pth 123456m {\"tehais\":[]}");
            });
            throw new AssertionError();
        } catch (EOFException expected) {}
        String traceRows=AuditLog.filter(log[0],"STUDY",false,"IMPORT #");
        expect(traceRows.split("\n").length==4);
        String id=traceRows.substring(traceRows.indexOf('#'),traceRows.indexOf('#')+9);
        expect(AuditLog.filter(log[0],"",true,id).contains("MS TRUNCATED"));
        expect(AuditLog.filter(log[0],"",false,id).split("\n").length==4);
        expect(!traceRows.contains("DONE") && !traceRows.contains("private") && !traceRows.contains("tehais") && !traceRows.contains("123456m"));
        try(ZipInputStream zip=new ZipInputStream(new ByteArrayInputStream(AuditLog.archive(summary,traceRows)))){
            expect(entry(zip,"summary.txt").equals(summary));
            expect(entry(zip,"events.txt").equals(traceRows));
            expect(zip.getNextEntry()==null);
        }
        String kept=AuditLog.without(log[0],"STUDY");
        expect(!kept.contains("STUDY") && kept.equals(rows.replace("1 STUDY ERROR IMPORT_FAILED\n","")));
        expect(AuditLog.without(log[0],"").equals(log[0]));
        expect(AuditLog.add(rows,0,"STUDY","IMPORT #11223344 AKAGI 4P ONNX SAVE 7MS /path",true).equals(rows));
        expect(AuditLog.add(rows,0,"UPDATE","IMPORT #11223344 AKAGI 4P ONNX SAVE 7MS",false).equals(rows));
        for (int i = 0; i < 220; i++) rows = AuditLog.add(rows, i * 60000L, "MANAGER", "LAUNCH", false);
        expect(rows.startsWith("219 ") && rows.endsWith("20 MANAGER OK LAUNCH\n"));
        expect(rows.split("\n").length == 200 && rows.length() <= AuditLog.MAX_LENGTH);
        System.out.println("AuditTest OK");
    }
}
