package com.nova.ai;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;

/**
 * v4.6 exported share entry only. MainActivity is no longer exported,
 * so other apps cannot spoof internal nova_action/nova_message extras.
 * Only SEND text/image is forwarded, with a fresh internal intent.
 */
public class ShareActivity extends Activity {
    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Intent in = getIntent();
        Intent out = new Intent(this, MainActivity.class);
        out.setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        if (in != null && Intent.ACTION_SEND.equals(in.getAction())) {
            String type = in.getType() == null ? "" : in.getType();
            if (type.startsWith("text/")) {
                String text = in.getStringExtra(Intent.EXTRA_TEXT);
                if (text != null && text.length() > 20000) text = text.substring(0, 20000);
                out.putExtra("shared_text", text == null ? "" : text);
            } else if (type.startsWith("image/")) {
                Uri uri = in.getParcelableExtra(Intent.EXTRA_STREAM);
                if (uri != null) {
                    out.putExtra("shared_image", uri);
                    out.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                }
            }
        }
        startActivity(out);
        finish();
    }
}
