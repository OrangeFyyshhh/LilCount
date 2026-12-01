package com.orangefish.lilcount;

import android.app.Application;
import android.content.Intent;
import android.os.Process;

import java.io.PrintWriter;
import java.io.StringWriter;

/** 兜底：任何未捕获异常都把堆栈画到一个页面上，方便没 logcat 的手机排查。 */
public class App extends Application {

    @Override
    public void onCreate() {
        super.onCreate();
        final Thread.UncaughtExceptionHandler fallback = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override
            public void uncaughtException(Thread t, Throwable e) {
                StringWriter sw = new StringWriter();
                e.printStackTrace(new PrintWriter(sw));
                try {
                    Intent i = new Intent(App.this, CrashActivity.class);
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                    i.putExtra("stack", "线程: " + t.getName() + "\n\n" + sw.toString());
                    startActivity(i);
                    Thread.sleep(500);
                } catch (Throwable ignored) {
                    // 拉不起页面就只能靠日志了
                }
                if (fallback != null) {
                    fallback.uncaughtException(t, e);
                } else {
                    Process.killProcess(Process.myPid());
                    System.exit(10);
                }
            }
        });
    }
}
