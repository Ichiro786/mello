package com.liskovsoft.smartyoutubetv2.tv.ui.adddevice;

import android.os.Bundle;
import com.liskovsoft.smartyoutubetv2.tv.ui.common.LeanbackActivity;

public class AddDeviceActivity extends LeanbackActivity {
    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        if (null == savedInstanceState) {
            getSupportFragmentManager().beginTransaction()
                    .replace(android.R.id.content, new AddDeviceFragment())
                    .commit();
        }
    }

    @Override
    public void finish() {
        super.finish();

        finishReally();
    }
}
