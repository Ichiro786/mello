package com.liskovsoft.smartyoutubetv2.tv.ui.profiles;

import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import com.liskovsoft.smartyoutubetv2.common.prefs.ProfilePresentation;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.bumptech.glide.Glide;
import com.liskovsoft.mediaserviceinterfaces.oauth.Account;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.YTSignInPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs.AccountSelectionPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.views.ProfilePickerView;
import com.liskovsoft.smartyoutubetv2.tv.BuildConfig;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.smartyoutubetv2.tv.ui.common.LeanbackActivity;
import com.liskovsoft.smartyoutubetv2.tv.ui.widgets.glass.TubioFocus;

import java.util.List;

import app.tubio.expressive.MelloProfiles;

/**
 * "Who's watching?" picker: Guest, signed-in accounts and a "+" (add account) circle.
 */
public class ProfilePickerActivity extends LeanbackActivity implements ProfilePickerView {
    private static final int[] PASTELS = {
            R.color.tubio_profiles_pink, R.color.tubio_profiles_blue, R.color.tubio_profiles_green,
            R.color.tubio_profiles_yellow, R.color.tubio_profiles_lilac
    };
    private LinearLayout mRow;
    private View mRoot;
    private boolean mFirstShow = true;
    private boolean mInteractive;

    @Override
    protected void onPause() {
        mInteractive = false;
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        mInteractive = true;
        if (showStorageError()) return;

        // Both boot and the rail arrive here, including a return from device-code sign-in.
        // Once a protected session hands off, retain its original picker for this Activity.
        if (mRoot == null && BuildConfig.EXPRESSIVE_TV && MelloProfiles.show(this, this::showClassic)) {
            return;
        }
        showClassic();
    }

    private boolean showStorageError() {
        if (!com.liskovsoft.youtubeapi.service.internal.MelloProfiles.isUnavailable()) return false;
        TextView status = new TextView(this);
        status.setGravity(android.view.Gravity.CENTER);
        status.setTextSize(20);
        status.setTextColor(0xfff2f0ed);
        status.setBackgroundColor(0xff151414);
        status.setText(R.string.mello_profile_storage_unavailable);
        setContentView(status);
        return true;
    }

    private boolean validClick(View view, ProfilePresentation binding) {
        if (!mInteractive || !view.isAttachedToWindow() || isDestroyed() || isFinishing() || showStorageError()) return false;
        if (binding.isCurrent()) return true;
        buildRow();
        return false;
    }

    private void showClassic() {
        if (showStorageError()) return;
        if (mRoot == null) {
            setContentView(R.layout.tubio_profiles_activity);
            mRoot = findViewById(R.id.tubio_profiles_root);
            mRow = findViewById(R.id.tubio_profiles_row);
        }
        // Also re-built after returning from sign-in (account list may have changed)
        buildRow();

        if (mFirstShow) {
            mFirstShow = false;
            mRoot.setAlpha(0f);
            com.liskovsoft.smartyoutubetv2.tv.ui.widgets.glass.ConvxMotion.animateFade(
                    mRoot, 1f, com.liskovsoft.smartyoutubetv2.tv.ui.widgets.glass.ConvxMotion.pageEnterDurationMs());
        }
    }

    private void buildRow() {
        AccountSelectionPresenter presenter = AccountSelectionPresenter.instance(this);
        ProfilePresentation binding = new ProfilePresentation();
        List<Account> accounts = presenter.getAccounts();

        mRow.removeAllViews();

        Account selected = null;
        if (accounts != null) {
            for (Account account : accounts) {
                if (account.isSelected()) {
                    selected = account;
                    break;
                }
            }
        }

        LayoutInflater inflater = LayoutInflater.from(this);

        // Guest = no account
        View guest = addItem(inflater, getString(R.string.tubio_profiles_guest));
        setupGlass(guest, R.drawable.tubio_profiles_ic_person);
        guest.setOnClickListener(v -> {
            if (!validClick(v, binding)) return;
            presenter.selectAccount(null);
            if (!showStorageError()) finish();
        });

        View focus = guest;

        if (accounts != null) {
            int index = 0;
            for (Account account : accounts) {
                View item = addItem(inflater, ProfilePresentation.label(accounts, index,
                        getString(R.string.mello_profiles_unnamed, index + 1)));
                bindAccount(item, account, index++);
                item.setOnClickListener(v -> {
                    if (!validClick(v, binding)) return;
                    if (!account.isSelected()) {
                        presenter.selectAccount(account);
                    }
                    if (!showStorageError()) finish();
                });

                if (account == selected) {
                    focus = item;
                }
            }
        }

        View add = addItem(inflater, getString(R.string.tubio_profiles_add));
        setupGlass(add, R.drawable.tubio_profiles_ic_add);
        add.setOnClickListener(v -> {
            if (validClick(v, binding)) YTSignInPresenter.instance(this).start();
        });

        focus.requestFocus();
    }

    private View addItem(LayoutInflater inflater, String name) {
        View item = inflater.inflate(R.layout.tubio_profiles_item, mRow, false);
        ((TextView) item.findViewById(R.id.tubio_profiles_name)).setText(name);
        // Scale the whole item (disc + name)
        TubioFocus.attach(item, TubioFocus.SCALE_BUTTON);
        mRow.addView(item); // keep the inflated params: they carry the item margins (gap between discs)
        return item;
    }

    private void setupGlass(View item, int iconRes) {
        item.findViewById(R.id.tubio_profiles_disc).setBackgroundResource(R.drawable.tubio_glass_circle);
        ImageView icon = item.findViewById(R.id.tubio_profiles_icon);
        icon.setImageResource(iconRes);
        icon.setVisibility(View.VISIBLE);
    }

    private void bindAccount(View item, Account account, int index) {
        GradientDrawable disc = new GradientDrawable();
        disc.setShape(GradientDrawable.OVAL);
        disc.setColor(getResources().getColor(PASTELS[index % PASTELS.length]));
        item.findViewById(R.id.tubio_profiles_disc).setBackground(disc);

        String name = account.getName();
        TextView initial = item.findViewById(R.id.tubio_profiles_initial);
        initial.setText(TextUtils.isEmpty(name) ? "?" : name.substring(0, 1).toUpperCase());

        String avatarUrl = account.getAvatarImageUrl();
        if (!TextUtils.isEmpty(avatarUrl)) {
            ImageView avatar = item.findViewById(R.id.tubio_profiles_avatar);
            Glide.with(this).load(avatarUrl).circleCrop().into(avatar);
        }
    }
}
