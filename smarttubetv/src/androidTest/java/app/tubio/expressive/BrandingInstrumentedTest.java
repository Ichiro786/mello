package app.tubio.expressive;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ResolveInfo;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.liskovsoft.smartyoutubetv2.tv.BuildConfig;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.List;

@RunWith(AndroidJUnit4.class)
public class BrandingInstrumentedTest {
    @Test
    public void toggleSwitchesTheOnlyPreviewTvLauncherAndPersistsTheChoice() {
        assumeTrue(BuildConfig.EXPRESSIVE_TV);
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        boolean old = ExpressiveBranding.youtubeStyle(app);
        try {
            check(app, false, "app.tubio.expressive.SelkaLauncher");
            check(app, true, "app.tubio.expressive.YoutubeStyleLauncher");
            check(app, false, "app.tubio.expressive.SelkaLauncher");
        } finally {
            assertTrue(ExpressiveBranding.INSTANCE.setYoutubeStyle(app, old));
        }
    }

    private static void check(Context app, boolean youtube, String launcher) {
        assertTrue(ExpressiveBranding.INSTANCE.setYoutubeStyle(app, youtube));
        assertEquals(youtube, ExpressiveBranding.youtubeStyle(app));
        Intent launch = new Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
                .setPackage(app.getPackageName());
        List<ResolveInfo> matches = app.getPackageManager().queryIntentActivities(launch, 0);
        assertEquals(1, matches.size());
        assertEquals(launcher, matches.get(0).activityInfo.name);
        assertEquals("com.liskovsoft.smartyoutubetv2.tv.ui.main.SplashActivity",
                matches.get(0).activityInfo.targetActivity);
        assertTrue(matches.get(0).activityInfo.applicationInfo.packageName.endsWith(".debug"));
    }
}
