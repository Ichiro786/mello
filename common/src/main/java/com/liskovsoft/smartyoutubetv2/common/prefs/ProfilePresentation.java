package com.liskovsoft.smartyoutubetv2.common.prefs;

import com.liskovsoft.mediaserviceinterfaces.oauth.Account;
import com.liskovsoft.youtubeapi.service.internal.MelloProfiles;

import java.text.NumberFormat;
import java.util.List;

/** One binding per chooser or settings screen. Display text never selects an account. */
public final class ProfilePresentation {
    private final Object ticket = MelloProfiles.selection();

    public boolean isCurrent() {
        return ticket != null && ticket == MelloProfiles.selection();
    }

    public boolean canEdit() {
        return isCurrent() && MelloProfiles.current() != null;
    }

    /** Slot zero can receive focus before the user has explicitly chosen Guest. */
    public int highlight(int selectedSlot) {
        if (!isCurrent()) return -1;
        return selectedSlot > 0 || MelloProfiles.isGuest() ? selectedSlot : -1;
    }

    /** Prefix duplicates so labels remain distinguishable even when the end is ellipsized. */
    public static String label(List<? extends Account> accounts, int index, String fallback) {
        String name = accounts.get(index).getName();
        if (name == null || name.trim().isEmpty()) return fallback;
        name = name.trim();
        int occurrence = 0;
        int count = 0;
        for (int i = 0; i < accounts.size(); i++) {
            String other = accounts.get(i).getName();
            if (other != null && name.equalsIgnoreCase(other.trim())) {
                ++count;
                if (i <= index) ++occurrence;
            }
        }
        return count < 2 ? name : NumberFormat.getIntegerInstance().format(occurrence) + " · " + name;
    }
}
