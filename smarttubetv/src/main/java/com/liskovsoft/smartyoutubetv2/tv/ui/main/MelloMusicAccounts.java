package com.liskovsoft.smartyoutubetv2.tv.ui.main;

import android.content.Context;
import com.convx.music.ui.tv.TubioBridge;
import com.convx.music.di.MusicStores;
import com.liskovsoft.youtubeapi.service.internal.MelloProfiles;
import com.liskovsoft.smartyoutubetv2.common.prefs.AppPrefs;

/** Use a new object per selection. A captured old menu callback cannot follow the active owner. */
final class MelloMusicAccounts {
    private static final AppPrefs.ProfileChangeListener LISTENER = MelloMusicAccounts::rebind;
    private static final MelloProfiles.MusicRevocation REVOKE = MusicStores::revokeEmbedded;
    private MelloMusicAccounts() {}

    static void install(Context app) {
        MelloProfiles.installMusicRevocation(REVOKE);
        AppPrefs.instance(app).addListener(LISTENER);
        rebind();
    }

    private static void rebind() {
        MusicStores.refresh();
        TubioBridge.setAccount(TubioMusicAccount.forCurrentProfile());
    }
}
