package com.liskovsoft.smartyoutubetv2.tv.ui.adddevice;

import android.graphics.Typeface;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;

import com.liskovsoft.smartyoutubetv2.common.app.presenters.AddDevicePresenter;
import com.liskovsoft.smartyoutubetv2.common.app.views.AddDeviceView;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.smartyoutubetv2.tv.ui.widgets.glass.TubioFocus;

/**
 * Tubio: link your phone. The pairing code is shown in glass chips.
 * The presenter delivers only the code (no link), so no QR code is drawn.
 */
public class AddDeviceFragment extends Fragment implements AddDeviceView {
    private AddDevicePresenter mAddDevicePresenter;
    private View mRoot;
    private LinearLayout mCodeView;
    private TextView mStatusView;
    private View mSpinner;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        mAddDevicePresenter = AddDevicePresenter.instance(getContext());
        mAddDevicePresenter.setView(this);
    }

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.tubio_adddevice_fragment, container, false);

        mRoot = view.findViewById(R.id.tubio_adddevice_root);
        mCodeView = view.findViewById(R.id.tubio_adddevice_code);
        mStatusView = view.findViewById(R.id.tubio_adddevice_status);
        mSpinner = view.findViewById(R.id.tubio_adddevice_spinner);

        View done = view.findViewById(R.id.tubio_adddevice_done);
        TubioFocus.attach(done, TubioFocus.SCALE_PILL);
        done.setOnClickListener(v -> mAddDevicePresenter.onActionClicked());
        done.requestFocus();

        mRoot.setAlpha(0f);
        com.liskovsoft.smartyoutubetv2.tv.ui.widgets.glass.ConvxMotion.animateFade(
                mRoot, 1f, com.liskovsoft.smartyoutubetv2.tv.ui.widgets.glass.ConvxMotion.fadeInDurationMs());

        return view;
    }

    @Override
    public void onActivityCreated(@Nullable Bundle savedInstanceState) {
        super.onActivityCreated(savedInstanceState);

        mAddDevicePresenter.onViewInitialized();
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        mAddDevicePresenter.onViewDestroyed();
    }

    @Override
    public void showCode(String userCode) {
        if (getContext() == null || mRoot == null || TextUtils.isEmpty(userCode)) {
            return;
        }

        // Presenter reports errors as plain messages through the same call; a pairing code is digits only.
        if (!userCode.matches("[\\d\\s\\-]+")) {
            mCodeView.removeAllViews();
            mSpinner.setVisibility(View.GONE);
            mStatusView.setText(userCode);
            return;
        }

        setCodeChips(userCode);
        mSpinner.setVisibility(View.VISIBLE);
        mStatusView.setText(R.string.tubio_adddevice_waiting);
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
            chip.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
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
