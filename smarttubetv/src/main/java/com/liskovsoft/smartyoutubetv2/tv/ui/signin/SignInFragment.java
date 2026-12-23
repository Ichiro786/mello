package com.liskovsoft.smartyoutubetv2.tv.ui.signin;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.compose.ui.platform.ComposeView;
import androidx.compose.ui.platform.ViewCompositionStrategy;
import androidx.fragment.app.Fragment;

import com.liskovsoft.smartyoutubetv2.common.app.presenters.SignInPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.views.SignInView;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import app.tubio.expressive.MelloSignInHost;
import app.tubio.expressive.SignInActions;
import app.tubio.expressive.SignInModel;

/**
 * Mello account linking: a Compose screen with a large on-device QR code, the code and URL
 * as a fallback, and waiting, success, expiry and error states with Retry and Cancel.
 * Reached from Profiles ("Add account") and Settings > Accounts. Cancel and Back return there.
 * The code lives only in {@link SignInModel} memory; it is never logged or saved.
 */
public class SignInFragment extends Fragment implements SignInView, SignInActions {
    private final Handler mMain = new Handler(Looper.getMainLooper());
    private final SignInModel mModel = new SignInModel();
    private SignInPresenter mSignInPresenter;
    private Runnable mOnSignedIn;
    private boolean mFinished;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        mSignInPresenter = SignInPresenter.instance(getContext());
        mSignInPresenter.setView(this);
    }

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        ComposeView view = new ComposeView(requireContext());
        view.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed.INSTANCE);
        MelloSignInHost.setContent(view, requireActivity(), mModel, this);
        return view;
    }

    @Override
    public void onActivityCreated(@Nullable Bundle savedInstanceState) {
        super.onActivityCreated(savedInstanceState);

        mModel.request();
        mSignInPresenter.onViewInitialized();
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        mMain.removeCallbacksAndMessages(null);
        mSignInPresenter.onViewDestroyed();
    }

    private void onMain(Runnable action) {
        if (Looper.myLooper() == Looper.getMainLooper()) action.run();
        else mMain.post(action);
    }

    private boolean alive() {
        return isAdded() && getActivity() != null && !getActivity().isFinishing();
    }

    // ----- SignInView (presenter → screen) -----

    @Override
    public void showCode(String userCode, String signInUrl) {
        showCode(userCode, signInUrl, null);
    }

    @Override
    public void showCode(String userCode, String signInUrl, String fullSignInUrl) {
        onMain(() -> {
            if (!alive()) return;
            if (TextUtils.isEmpty(signInUrl) || TextUtils.isEmpty(userCode)) {
                // Presenters report errors as (message, ""). The message is not shown: it can
                // carry request details. Offline is the one cause a viewer can fix from here.
                mModel.failed(MelloSignInHost.online(getContext()));
                return;
            }
            mModel.code(userCode, signInUrl, fullSignInUrl);
        });
    }

    @Override
    public void showSignedIn(Runnable done) {
        onMain(() -> {
            if (!alive()) {
                done.run();
                return;
            }
            mOnSignedIn = done;
            mModel.completed();
        });
    }

    @Override
    public void close() {
        onMain(() -> {
            if (getActivity() != null) {
                getActivity().finish();
            }
        });
    }

    // ----- SignInActions (screen → presenter) -----

    @Override
    public void retry() {
        mModel.request();
        mSignInPresenter.retry();
    }

    @Override
    public void cancel() {
        mSignInPresenter.stopWaiting();
        mSignInPresenter.onActionClicked();
    }

    @Override
    public void openOnTv(@NonNull String url) {
        Utils.openLinkExt(getContext(), url);
    }

    @Override
    public void expired() {
        // The screen no longer offers this code: stop polling for it.
        mSignInPresenter.stopWaiting();
    }

    @Override
    public void finished() {
        if (mFinished) return;
        mFinished = true;
        Runnable done = mOnSignedIn;
        mOnSignedIn = null;
        if (done != null) done.run();
        else close();
    }
}
