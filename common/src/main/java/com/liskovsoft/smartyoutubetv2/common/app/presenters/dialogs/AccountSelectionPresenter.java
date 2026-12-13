package com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs;

import com.liskovsoft.youtubeapi.service.internal.MelloProfiles;
import android.annotation.SuppressLint;
import android.content.Context;

import com.liskovsoft.mediaserviceinterfaces.ServiceManager;
import com.liskovsoft.mediaserviceinterfaces.SignInService;
import com.liskovsoft.mediaserviceinterfaces.oauth.Account;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.base.BasePresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.settings.AccountSettingsPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.views.ProfilePickerView;
import com.liskovsoft.smartyoutubetv2.common.misc.MediaServiceManager;
import com.liskovsoft.smartyoutubetv2.common.prefs.AccountsData;
import com.liskovsoft.smartyoutubetv2.common.prefs.GeneralData;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager;

import java.util.ArrayList;
import java.util.List;

public class AccountSelectionPresenter extends BasePresenter<Void> {
    private static final String TAG = AccountSelectionPresenter.class.getSimpleName();
    @SuppressLint("StaticFieldLeak")
    private static AccountSelectionPresenter sInstance;
    private final SignInService mSignInService;

    public AccountSelectionPresenter(Context context) {
        super(context);
        ServiceManager service = YouTubeServiceManager.instance();
        mSignInService = service.getSignInService();
    }

    public static AccountSelectionPresenter instance(Context context) {
        if (sInstance == null) {
            sInstance = new AccountSelectionPresenter(context);
        }

        sInstance.setContext(context);

        return sInstance;
    }

    public void show() {
        show(false);
    }

    public void show(boolean force) {
        if (MelloProfiles.current() != null && !AccountsData.instance(getContext()).isSelectAccountOnBootEnabled() && !force) {
            // user don't want to see the picker on boot
            return;
        }

        // TUBIO: shown on boot even without accounts (Guest + "+"): a streaming-service first run,
        // and the only way in to add a profile without digging into settings.
        getViewManager().startView(ProfilePickerView.class);
    }

    public List<Account> getAccounts() {
        List<Account> accounts = mSignInService.getAccounts();
        return accounts != null ? accounts : new ArrayList<>();
    }

    public Account getSelectedAccount() {
        return mSignInService.getSelectedAccount();
    }

    public void nextAccountOrDialog() {
        MediaServiceManager.instance().loadAccounts(this::nextAccountOrDialog);
    }

    public void unhold() {
        sInstance = null;
    }

    private void nextAccountOrDialog(List<Account> accounts) {
        if (accounts == null || accounts.isEmpty()) {
            AccountSettingsPresenter.instance(getContext()).show();
            return;
        }

        Account current = null;

        for (Account account : accounts) {
            if (account.isSelected()) {
                current = account;
                break;
            }
        }

        int index = -1;
        for (int i = 0; i < accounts.size(); i++) {
            if (accounts.get(i) == current) { index = i; break; }
        }

        int nextIndex = index + 1;
        // null == 'without account'
        selectAccount(nextIndex == accounts.size() ? null : accounts.get(nextIndex));
        //selectAccount(accounts.get(nextIndex == accounts.size() ? 0 : nextIndex));
    }

    public void selectAccount(Account account) {
        Object before = MelloProfiles.selection();
        if (before == null || (account == null ? MelloProfiles.isGuest() : account == getSelectedAccount())) return;
        GeneralData generalData = GeneralData.instance(getContext());
        mSignInService.selectAccount(account);
        Object active = MelloProfiles.current();
        if (before == MelloProfiles.selection() || active == null) return;
        Utils.updateChannels(getContext());
        if (MelloProfiles.isGuest() || !MelloProfiles.isCurrent(active)) return;

        generalData.applyHistoryOnSelection(active);
    }
}
