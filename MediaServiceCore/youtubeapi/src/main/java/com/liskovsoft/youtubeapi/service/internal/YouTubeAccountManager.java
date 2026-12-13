package com.liskovsoft.youtubeapi.service.internal;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.liskovsoft.googlecommon.common.models.auth.AccessToken;
import com.liskovsoft.mediaserviceinterfaces.SignInService.OnAccountChange;
import com.liskovsoft.mediaserviceinterfaces.oauth.Account;
import com.liskovsoft.sharedutils.misc.WeakHashSet;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.sharedutils.prefs.GlobalPreferences;
import com.liskovsoft.youtubeapi.app.AppService;
import com.liskovsoft.youtubeapi.auth.V2.AuthService;
import com.liskovsoft.googlecommon.common.models.auth.UserCode;
import com.liskovsoft.googlecommon.common.models.auth.info.AccountInt;
import com.liskovsoft.sharedutils.rx.RxHelper;
import com.liskovsoft.youtubeapi.service.YouTubeSignInService;
import com.liskovsoft.googlecommon.service.oauth.YouTubeAccount;

import io.reactivex.Observable;

import java.util.List;
import java.util.ArrayList;
import android.content.Context;

public class YouTubeAccountManager {
    private static final String TAG = YouTubeAccountManager.class.getSimpleName();
    private static YouTubeAccountManager sInstance;
    private final YouTubeSignInService mSignInService;
    private final WeakHashSet<OnAccountChange> mListeners = new WeakHashSet<>();

    private YouTubeAccountManager(YouTubeSignInService signInService) {
        mSignInService = signInService;
        MelloProfiles.observeFailure(this::onAccountChanged);
    }

    public static synchronized YouTubeAccountManager instance(YouTubeSignInService signInService) {
        if (sInstance == null) {
            sInstance = new YouTubeAccountManager(signInService);
        }

        return sInstance;
    }

    public Observable<String> signInObserve() {
        final Object ticket = MelloProfiles.selection();
        return RxHelper.createLong(emitter -> {
            if (ticket == null || ticket != MelloProfiles.selection()) {
                RxHelper.onError(emitter, "Profiles not ready. Please try again.");
                return;
            }
            UserCode userCodeResult = getAuthService().getUserCode();

            if (userCodeResult == null) {
                RxHelper.onError(emitter, "User code result is empty");
                return;
            }

            emitter.onNext(userCodeResult.getUserCode());

            try {
                AccessToken token = getAuthService().getAccessTokenWait(userCodeResult.getDeviceCode());

                if (emitter.isDisposed()) return;
                List<AccountInt> rows = getAuthService().getEnrolledAccounts(token);
                if (emitter.isDisposed()) return;
                if (rows == null || token == null || token.getRefreshToken() == null ||
                        !enroll(ticket, rows, token.getRefreshToken())) {
                    RxHelper.onError(emitter, "Profile could not be safely saved. Please try again.");
                    return;
                }

                emitter.onComplete();
            } catch (InterruptedException e) {
                // NOP
            }
        });
    }

    @Nullable
    public List<Account> getAccounts() {
        return MelloProfiles.accounts();
    }

    private boolean enroll(Object ticket, List<AccountInt> rows, String refreshToken) {
        List<YouTubeAccount> entries = new ArrayList<>();
        for (AccountInt row : rows) {
            if (row == null || row.isDisabled()) continue;
            YouTubeAccount account = YouTubeAccount.from(row);
            account.setRefreshToken(refreshToken);
            if (!account.isEmpty()) entries.add(account);
        }
        synchronized (mSignInService) {
            if (!MelloProfiles.enroll(ticket, entries)) return false;
            onAccountChanged();
            return true;
        }
    }

    public void selectAccount(Account newAccount) {
        synchronized (mSignInService) {
            if (MelloProfiles.select(newAccount)) onAccountChanged();
        }
    }

    public void removeAccount(Account account) {
        synchronized (mSignInService) {
            if (MelloProfiles.remove(account)) onAccountChanged();
        }
    }

    public Account getSelectedAccount() {
        return MelloProfiles.selected();
    }

    public void init() {
        Context context = GlobalPreferences.context();
        if (context != null && MelloProfiles.initialize(context.getNoBackupFilesDir())) {
            notifyListeners();
        }
    }

    public void protectionChanged() {
        synchronized (mSignInService) {
            onAccountChanged();
        }
    }

    public void addOnAccountChange(OnAccountChange listener) {
        if (!mListeners.contains(listener)) {
            if (listener instanceof MediaServicePrefs) {
                mListeners.add(0, listener);
            } else {
                mListeners.add(listener);
            }
        }
    }

    private void onAccountChanged() {
        mSignInService.invalidateCache();
        AppService.instance().invalidateCache(); // regenerate visitor data
        FormatInfoWrapper.resetClient();

        notifyListeners();
    }

    public void syncStorage() {
        // The provider has no stable row identifier in this response. Never merge a fresh row
        // into an existing local owner using name, email, a token, or collection position.
    }

    private void notifyListeners() {
        final Object ticket = MelloProfiles.selection();
        Account account = getSelectedAccount();

        // Fix sign in bug
        mListeners.forEach(listener -> {
            if (listener instanceof MediaServicePrefs) {
                listener.onAccountChanged(account);
            } else {
                RxHelper.runUser(() -> {
                    if (ticket == MelloProfiles.selection()) listener.onAccountChanged(account);
                });
            }
        });
    }

    @NonNull
    private static AuthService getAuthService() {
        return AuthService.instance();
    }
}
