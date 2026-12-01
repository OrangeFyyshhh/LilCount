package com.orangefish.lilcount;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.widget.HorizontalScrollView;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.PrintWriter;
import java.io.StringWriter;

/** 展示崩溃堆栈的纯文本页。 */
public class CrashActivity extends Activity {

    public static void show(Context ctx, Throwable t) {
        StringWriter sw = new StringWriter();
        t.printStackTrace(new PrintWriter(sw));
        try {
            Intent i = new Intent(ctx, CrashActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            i.putExtra("stack", sw.toString());
            ctx.startActivity(i);
        } catch (Throwable ignored) {}
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        String stack = getIntent() != null ? getIntent().getStringExtra("stack") : null;
        if (stack == null) stack = "没有拿到堆栈信息";
        ScrollView v = new ScrollView(this);
        v.setBackgroundColor(Color.parseColor("#0E1116"));
        HorizontalScrollView h = new HorizontalScrollView(this);
        TextView tv = new TextView(this);
        tv.setTextColor(Color.parseColor("#FF9A9A"));
        tv.setTextSize(11);
        tv.setPadding(30, 70, 30, 40);
        tv.setTextIsSelectable(true);
        tv.setText("LilCount 崩溃信息（截图发我即可）\n\n" + stack);
        h.addView(tv);
        v.addView(h);
        setContentView(v);
    }
}
