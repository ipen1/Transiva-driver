package com.transiva.app;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

/** Routes notifications posted by earlier releases to the original order chat. */
public final class E2eeActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        Intent source = getIntent();
        Intent target = E2eeWorker.openRoom(this, source.getStringExtra("channel"), source);
        if (target != null) startActivity(target);
        finish();
    }
}
