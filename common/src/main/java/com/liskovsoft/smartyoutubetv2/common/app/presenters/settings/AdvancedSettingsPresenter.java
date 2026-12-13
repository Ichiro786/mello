package com.liskovsoft.smartyoutubetv2.common.app.presenters.settings;

import android.content.Context;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.base.BasePresenter;

/**
 * Rarely used settings. Nothing is removed from the app, everything lives here.
 */
public class AdvancedSettingsPresenter extends BasePresenter<Void> {
    private AdvancedSettingsPresenter(Context context) {
        super(context);
    }

    public static AdvancedSettingsPresenter instance(Context context) {
        return new AdvancedSettingsPresenter(context);
    }

    public void show() {
        Context context = getContext();
        AppDialogPresenter dialog = AppDialogPresenter.instance(context);

        SettingsGrouping.appendButton(context, dialog, context.getString(R.string.settings_general),
                () -> GeneralSettingsPresenter.instance(context).show());
        SettingsGrouping.appendButton(context, dialog, context.getString(R.string.auto_frame_rate),
                () -> AutoFrameRateSettingsPresenter.instance(context).show());
        SettingsGrouping.appendButton(context, dialog, context.getString(R.string.settings_search),
                () -> SearchSettingsPresenter.instance(context).show());
        SettingsGrouping.appendButton(context, dialog, context.getString(R.string.dearrow_provider),
                () -> DeArrowSettingsPresenter.instance(context).show());
        SettingsGrouping.appendButton(context, dialog, context.getString(R.string.app_backup_restore),
                () -> BackupSettingsPresenter.instance(context).show());

        dialog.showDialog(context.getString(R.string.tubio_settings_advanced));
    }
}
