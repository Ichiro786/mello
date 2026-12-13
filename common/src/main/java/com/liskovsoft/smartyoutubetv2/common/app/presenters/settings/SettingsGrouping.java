package com.liskovsoft.smartyoutubetv2.common.app.presenters.settings;

import android.content.Context;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.UiOptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter;

/**
 * Helper to move the long tail of a settings screen into an "Advanced…" sub-dialog.
 */
final class SettingsGrouping {
    interface Filler {
        void fill(AppDialogPresenter dialog);
    }

    private SettingsGrouping() {
    }

    static void appendAdvanced(Context context, AppDialogPresenter parent, CharSequence title, Runnable onFinish, Filler filler) {
        parent.appendSingleButton(UiOptionItem.from(context.getString(R.string.tubio_settings_advanced_more), optionItem -> {
            AppDialogPresenter dialog = AppDialogPresenter.instance(context);
            filler.fill(dialog);
            dialog.showDialog(title, onFinish);
        }));
    }

    static void appendButton(Context context, AppDialogPresenter dialog, String title, Runnable onClick) {
        dialog.appendSingleButton(UiOptionItem.from(title, optionItem -> onClick.run()));
    }
}
