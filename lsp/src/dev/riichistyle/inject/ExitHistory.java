package dev.riichistyle.inject;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.os.Build;
import android.widget.TextView;

/** Requested manually in the game process. No system log permission or external storage. */
final class ExitHistory {
    static AlertDialog show(Activity host, java.util.concurrent.ExecutorService worker) {
        if (host.isFinishing() || host.isDestroyed()) return null;
        TextView content = new TextView(host);
        content.setTextIsSelectable(true);
        content.setTextSize(15);
        int pad = Math.round(18 * host.getResources().getDisplayMetrics().density);
        content.setPadding(pad,pad,pad,pad);
        android.widget.ScrollView scroll = new android.widget.ScrollView(host);
        scroll.addView(content);
        AlertDialog report = new AlertDialog.Builder(host).setTitle("启动诊断 · " + ModuleInfo.MODULE_VERSION)
                .setView(scroll).setPositiveButton("关闭",null).show();
        if (Build.VERSION.SDK_INT < 30) {
            content.setText("Android 11 以下没有系统退出历史接口，请核对游戏崩溃日志。");
            return report;
        }
        content.setText("正在查询游戏主进程的退出记录…");
        Context app = host.getApplicationContext();
        worker.execute(() -> {
            String value;
            try {
                value = Api30.read(app);
            } catch (RuntimeException | LinkageError ex) {
                value = "读取退出记录失败 · " + ex.getClass().getSimpleName();
            }
            final String result = value;
            host.runOnUiThread(() -> {
                if (!host.isFinishing() && !host.isDestroyed() && report.isShowing()) content.setText(result);
            });
        });
        return report;
    }
    private static final class Api30 {
        static String read(Context app) {
            ActivityManager manager = app.getSystemService(ActivityManager.class);
            if (manager == null) return "系统进程管理服务不可用";
            ExitSummary summary = new ExitSummary();
            for (ApplicationExitInfo item : manager.getHistoricalProcessExitReasons(app.getPackageName(),0,32)) {
                if (item != null) summary.add(item.getProcessName(), item.getTimestamp(), item.getReason(), item.getStatus());
            }
            return summary.report();
        }
    }
}
