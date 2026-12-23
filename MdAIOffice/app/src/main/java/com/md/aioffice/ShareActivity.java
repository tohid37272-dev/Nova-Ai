package com.md.aioffice;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

/** Share-text import: Instagram/Facebook থেকে share করলে এখানে আসে। */
public class ShareActivity extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        String text = null;
        Intent in = getIntent();
        if (in != null && Intent.ACTION_SEND.equals(in.getAction())) {
            text = in.getStringExtra(Intent.EXTRA_TEXT);
            if (text == null) text = in.getStringExtra(Intent.EXTRA_SUBJECT);
        }
        Intent i = new Intent(this, MainActivity.class);
        if (text != null) i.putExtra("share_text", text);
        i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
        startActivity(i);
        finish();
    }
}
