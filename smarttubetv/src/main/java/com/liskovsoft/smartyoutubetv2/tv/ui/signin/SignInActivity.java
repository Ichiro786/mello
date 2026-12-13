package com.liskovsoft.smartyoutubetv2.tv.ui.signin;

import android.os.Bundle;
import com.liskovsoft.smartyoutubetv2.tv.ui.common.LeanbackActivity;

public class SignInActivity extends LeanbackActivity {
    private static boolean sOpenedFromMusic;

    /** The next sign-in screen was opened by Tubio Music and should close back to it. */
    public static void openedFromMusic() {
        sOpenedFromMusic = true;
    }

    @Override
    protected boolean returnsToCaller() {
        return sOpenedFromMusic;
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        sOpenedFromMusic = false;
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        if (null == savedInstanceState) {
            getSupportFragmentManager().beginTransaction()
                    .replace(android.R.id.content, new SignInFragment())
                    .commit();
        }
    }

    @Override
    public void finish() {
        super.finish();

        finishReally();
    }
}
