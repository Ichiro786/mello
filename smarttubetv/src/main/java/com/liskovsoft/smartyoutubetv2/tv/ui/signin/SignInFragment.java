package com.liskovsoft.smartyoutubetv2.tv.ui.signin;

import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;

import com.liskovsoft.smartyoutubetv2.common.app.presenters.SignInPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.views.SignInView;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.smartyoutubetv2.tv.ui.widgets.glass.ConvxMotion;
import com.liskovsoft.smartyoutubetv2.tv.ui.widgets.glass.TubioFocus;

/**
 * Tubio sign-in. QR code (drawn on device) on the left, URL + code chips on the right.
 * Reached only when the user adds a profile ("+" in Who's watching, or Settings > Accounts > Add account).
 */
public class SignInFragment extends Fragment implements SignInView {
    private SignInPresenter mSignInPresenter;
    private String mFullSignInUrl;
    private View mRoot;
    private ImageView mQrView;
    private TextView mUrlView;
    private LinearLayout mCodeView;
    private TextView mStatusView;
    private View mSpinner;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        mSignInPresenter = SignInPresenter.instance(getContext());
        mSignInPresenter.setView(this);
    }

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.tubio_signin_fragment, container, false);

        mRoot = view.findViewById(R.id.tubio_signin_root);
        mQrView = view.findViewById(R.id.tubio_signin_qr);
        mUrlView = view.findViewById(R.id.tubio_signin_url);
        mCodeView = view.findViewById(R.id.tubio_signin_code);
        mStatusView = view.findViewById(R.id.tubio_signin_status);
        mSpinner = view.findViewById(R.id.tubio_signin_spinner);

        View cancel = view.findViewById(R.id.tubio_signin_cancel);
        View browser = view.findViewById(R.id.tubio_signin_browser);
        TubioFocus.attach(cancel, TubioFocus.SCALE_PILL);
        TubioFocus.attach(browser, TubioFocus.SCALE_PILL);
        cancel.setOnClickListener(v -> mSignInPresenter.onActionClicked());
        browser.setOnClickListener(v -> {
            if (mFullSignInUrl != null) {
                Utils.openLinkExt(getContext(), mFullSignInUrl);
            }
        });
        browser.setVisibility(View.GONE); // shown once there is a link to open
        cancel.requestFocus();

        // Nothing code-related is visible until a real code arrives
        mQrView.setVisibility(View.INVISIBLE);

        mRoot.setAlpha(0f);
        ConvxMotion.animateFade(mRoot, 1f, ConvxMotion.fadeInDurationMs());

        return view;
    }

    @Override
    public void onActivityCreated(@Nullable Bundle savedInstanceState) {
        super.onActivityCreated(savedInstanceState);

        mSignInPresenter.onViewInitialized();
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        mSignInPresenter.onViewDestroyed();
    }

    @Override
    public void showCode(String userCode, String signInUrl) {
        showCode(userCode, signInUrl, null);
    }

    @Override
    public void showCode(String userCode, String signInUrl, String fullSignInUrl) {
        if (getContext() == null || mRoot == null || TextUtils.isEmpty(userCode)) {
            return;
        }

        if (TextUtils.isEmpty(signInUrl)) {
            // Presenter reports errors as (message, "")
            mSpinner.setVisibility(View.GONE);
            mStatusView.setText(userCode);
            return;
        }

        mFullSignInUrl = fullSignInUrl != null ? fullSignInUrl : signInUrl;

        mUrlView.setText(signInUrl.replaceFirst("^https?://", "").replaceFirst("^www\\.", ""));
        setCodeChips(userCode);

        Bitmap qr = TubioQrCode.encode(mFullSignInUrl);
        if (qr != null) {
            BitmapDrawable drawable = new BitmapDrawable(getResources(), qr);
            drawable.setFilterBitmap(false); // crisp modules when scaled up
            mQrView.setImageDrawable(drawable);
            mQrView.setAlpha(0f);
            mQrView.setVisibility(View.VISIBLE);
            ConvxMotion.animateArtworkReveal(mQrView, 1f);
        }

        mSpinner.setVisibility(View.VISIBLE);
        mStatusView.setText(R.string.tubio_signin_waiting);

        View browser = getView() != null ? getView().findViewById(R.id.tubio_signin_browser) : null;
        if (browser != null) {
            browser.setVisibility(View.VISIBLE);
        }
    }

    private void setCodeChips(String userCode) {
        mCodeView.removeAllViews();

        String[] groups = userCode.trim().split("[\\s\\-]+");
        float density = getResources().getDisplayMetrics().density;

        for (String group : groups) {
            if (group.isEmpty()) {
                continue;
            }
            TextView chip = new TextView(getContext());
            chip.setText(group);
            chip.setTextSize(26);
            chip.setLetterSpacing(0.14f);
            chip.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
            chip.setTextColor(ContextCompat.getColor(getContext(), R.color.tubio_text_primary));
            chip.setGravity(Gravity.CENTER);
            chip.setBackgroundResource(R.drawable.tubio_glass_pill);
            int padH = (int) (16 * density);
            int padV = (int) (8 * density);
            chip.setPadding(padH, padV, padH, padV);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            int margin = (int) (5 * density);
            lp.setMargins(margin, 0, margin, 0);
            mCodeView.addView(chip, lp);
        }
    }

    @Override
    public void close() {
        if (getActivity() != null) {
            getActivity().finish();
        }
    }
}
