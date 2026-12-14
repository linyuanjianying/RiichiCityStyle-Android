package dev.riichistyle.manager;

import java.net.URI;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class ReleaseInfo {
    static final String REPO = "linyuanjianying/RiichiCityStyle-Android";
    static final String API = "https://api.github.com/repos/" + REPO + "/releases/latest";
    final String version, url, digest;
    final int code;
    final long size;

    static void require(boolean ok, String message) {
        if (!ok) throw new IllegalArgumentException(message);
    }

    static String version(String tag) {
        Matcher m = Pattern.compile("v?([0-9]{1,8}\\.[0-9]{1,8}\\.[0-9]{1,8}-android\\.[1-9][0-9]{0,8})").matcher(tag);
        require(m.matches(), "正式版标签格式不支持");
        return m.group(1);
    }

    static final int MAX_APK = 256 * 1024 * 1024;
    static final int MAX_DIGEST_INPUT = 4096;
    static boolean matchesLocalSnapshot(String expected,String current,long expectedRevision,long currentRevision){
        return expected!=null && current!=null && expected.length()<=MAX_DIGEST_INPUT
                && expectedRevision==currentRevision && expected.equals(current);
    }
    static void checkUpgrade(String name, long candidate, long installed) {
        require(name != null && name.equals(version(name)), "管理器版本名异常");
        require(candidate > installed && candidate == Long.parseLong(name.substring(name.lastIndexOf('.') + 1)),
                "版本不符或非升级");
    }

    // An empty field explicitly selects the existing manual digest comparison path.
    static boolean verifyLocalDigest(String input, String name, String actual) {
        require(input != null && input.length() <= MAX_DIGEST_INPUT, "摘要输入过长");
        require(actual != null && actual.matches("[0-9a-f]{64}"), "安装包摘要无效");
        if (input.isEmpty()) return false;
        String text = input.replaceAll("^[ \\t\\r\\n]+|[ \\t\\r\\n]+$", "");
        if (text.matches("(?i)(?:sha256:)?[0-9a-f]{64}")) {
            require(actual.equalsIgnoreCase(text.substring(text.length() - 64)), "安装包摘要不符");
            return true;
        }
        String arm = asset(name, false), universal = asset(name, true);
        String source = "RiichiCityStyle-" + version(name) + "-manager-source.zip";
        Pattern row = Pattern.compile("([0-9a-fA-F]{64})\\s+\\*?([a-zA-Z0-9._-]+)");
        java.util.Set<String> seen = new java.util.HashSet<>();
        boolean matched = false;
        String[] lines=text.split("\\r?\\n",-1);
        int count=lines.length;
        if(count>0 && lines[count-1].isEmpty())count--;
        for(int i=0;i<count;i++){
            Matcher m = row.matcher(lines[i]);
            require(m.matches(), "清单格式错误");
            String file = m.group(2);
            require(seen.add(file), "清单条目重复");
            if (file.equals(source)) continue;
            require(file.equals(arm) || file.equals(universal), "清单版本或文件名不符");
            if (actual.equalsIgnoreCase(m.group(1))) matched = true;
        }
        require(matched, "清单中无匹配安装包");
        return true;
    }

    interface Checkpoint { void check() throws java.io.IOException; }
    static String copyApk(java.io.InputStream in, java.io.OutputStream out, Checkpoint guard) throws Exception {
        MessageDigest hash = MessageDigest.getInstance("SHA-256");
        byte[] buffer = new byte[32768];
        int total = 0;
        while (true) {
            guard.check();
            int n = in.read(buffer, 0, Math.min(buffer.length, MAX_APK - total + 1));
            if (n < 0) break;
            require(n > 0 && n <= MAX_APK - total, "安装包大小异常");
            guard.check();
            out.write(buffer, 0, n);
            hash.update(buffer, 0, n);
            total += n;
        }
        require(total > 0, "安装包为空");
        return hex(hash);
    }

    static String asset(String tag) { return asset(tag,false); }
    static String asset(String tag, boolean universal) {
        return "RiichiCityStyle-" + version(tag) + (universal ? "-universal.apk" : ".apk");
    }

    ReleaseInfo(String tag, String url, long size, String digest) {
        this(tag,url,size,digest,false);
    }
    ReleaseInfo(String tag, String url, long size, String digest, boolean universal) {
        version = version(tag);
        code = Integer.parseInt(version.substring(version.lastIndexOf('.') + 1));
        require(url.equals("https://github.com/" + REPO + "/releases/download/" + tag + "/" + asset(tag,universal)), "管理器下载地址不匹配");
        require(size > 0 && size <= MAX_APK, "发布大小异常");
        require(digest != null && digest.matches("sha256:[0-9A-Fa-f]{64}"), "缺少有效 GitHub SHA-256，已禁止下载");
        this.digest = digest.substring(7);
        this.size = size;
        this.url = url;
    }

    void verify(long bytes, MessageDigest hash) {
        require(bytes == size, "APK 大小不符");
        require(digest.equalsIgnoreCase(hex(hash)), "APK SHA-256 不符");
    }

    private static String hex(MessageDigest hash) {
        StringBuilder hex = new StringBuilder(64);
        for (byte b : hash.digest()) hex.append(Integer.toHexString((b & 255) + 256).substring(1));
        return hex.toString();
    }

    static String prefix(String input) {
        if (input.isEmpty()) return "";
        URI u = URI.create(input);
        require("https".equalsIgnoreCase(u.getScheme()) && u.getHost() != null && u.getRawUserInfo() == null
                && u.getRawFragment() == null && u.getRawQuery() == null && u.getPort() < 65536
                && u.getRawPath().matches("[/A-Za-z0-9_.~-]*"), "请输入 HTTPS 加速前缀，不含账号或参数");
        return input.endsWith("/") ? input : input + "/";
    }

    static void route(URI u, String prefix) {
        String host = u.getHost() == null ? "" : u.getHost().toLowerCase(Locale.ROOT);
        boolean github = host.equals("github.com") || host.equals("release-assets.githubusercontent.com")
                || host.equals("objects.githubusercontent.com");
        require("https".equalsIgnoreCase(u.getScheme()) && u.getRawUserInfo() == null && u.getRawFragment() == null
                && ((github && (u.getPort() == -1 || u.getPort() == 443)) || (!prefix.isEmpty()
                && URI.create(prefix).getRawAuthority().equalsIgnoreCase(u.getRawAuthority()))), "已阻止不可信重定向");
    }
}
