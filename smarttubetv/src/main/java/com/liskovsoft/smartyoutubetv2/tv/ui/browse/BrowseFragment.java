package com.liskovsoft.smartyoutubetv2.tv.ui.browse;

import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentTransaction;
import androidx.leanback.app.BrowseSupportFragment;
import androidx.leanback.app.HeadersSupportFragment;
import androidx.leanback.widget.ArrayObjectAdapter;
import androidx.leanback.widget.HeaderItem;
import androidx.leanback.widget.ListRowPresenter;
import androidx.leanback.widget.PageRow;
import androidx.leanback.widget.Presenter;
import androidx.leanback.widget.PresenterSelector;
import androidx.leanback.widget.TitleHelper;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.BrowseSection;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.SettingsGroup;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;
import com.liskovsoft.smartyoutubetv2.common.app.models.errors.ErrorFragmentData;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.BrowsePresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.SearchPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.SplashPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.views.BrowseView;
import com.liskovsoft.smartyoutubetv2.common.misc.CrashRestorer;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.smartyoutubetv2.tv.presenter.IconHeaderItemPresenter;
import com.liskovsoft.smartyoutubetv2.tv.ui.browse.dialog.ErrorDialogFragment;
import com.liskovsoft.smartyoutubetv2.tv.ui.mod.leanback.headers.ExtendedHeadersSupportFragment;
import com.liskovsoft.smartyoutubetv2.tv.ui.mod.leanback.misc.ProgressBarManager;
import com.liskovsoft.smartyoutubetv2.tv.ui.widgets.browse.NavigateTitleView;
import com.liskovsoft.smartyoutubetv2.tv.ui.widgets.browse.TubioSpotlightView;
import com.liskovsoft.smartyoutubetv2.tv.ui.widgets.browse.TubioTabCapsule;
import com.liskovsoft.smartyoutubetv2.common.prefs.MainUIData;
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import androidx.leanback.widget.ObjectAdapter;

import java.util.ArrayList;
import java.util.List;

import java.util.HashMap;
import java.util.Map;

/*
 * Main class to show BrowseFragment with header and rows of videos
 */
public class BrowseFragment extends BrowseSupportFragment implements BrowseView, SpotlightHost {
    private static final String TAG = BrowseFragment.class.getSimpleName();
    private ArrayObjectAdapter mSectionRowAdapter;
    private BrowsePresenter mBrowsePresenter;
    private Map<Integer, BrowseSection> mSections;
    private BrowseSectionFragmentFactory mSectionFragmentFactory;
    private Handler mHandler;
    private ProgressBarManager mProgressBarManager;
    private boolean mIsFragmentCreated;
    private boolean mFocusOnContent;
    private CrashRestorer mCrashRestorer;
    private TubioSpotlightView mSpotlight; // TUBIO: hero behind the rows
    private TubioTabCapsule mCapsule; // TUBIO: glass tab capsule (top center)
    private static final int MAX_CAPSULE_TABS = 6;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(null);

        if (getContext() == null) {
            return;
        }
        
        mCrashRestorer = new CrashRestorer(getContext(), savedInstanceState);
        mIsFragmentCreated = true;

        mSections = new HashMap<>();
        mHandler = new Handler();
        mBrowsePresenter = BrowsePresenter.instance(getContext());
        mBrowsePresenter.setView(this);
        mProgressBarManager = new ProgressBarManager();

        setupAdapter();
        setupFragmentFactory();
        setupUi();

        enableMainFragmentScaling(false);
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);

        // Called when the activity is paused
        mCrashRestorer.persistHeaderIndex(outState, getSelectedPosition());
        mCrashRestorer.persistVideo(outState, mBrowsePresenter.getCurrentVideo());
    }

    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        View root = super.onCreateView(inflater, container, savedInstanceState);

        mProgressBarManager.setRootView((ViewGroup) root);

        // TUBIO: spotlight hero behind everything else (rows, sidebar, title bar)
        if (root instanceof ViewGroup && getContext() != null) {
            mSpotlight = new TubioSpotlightView(getContext());
            ((ViewGroup) root).addView(mSpotlight, 0,
                    new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }

        setupCapsule();

        return root;
    }

    /**
     * TUBIO: top glass tab capsule. Tabs mirror the essential (default) sidebar sections, Settings excluded.
     */
    private void setupCapsule() {
        if (!(getTitleView() instanceof NavigateTitleView)) {
            return;
        }

        mCapsule = ((NavigateTitleView) getTitleView()).getTabCapsule();

        if (mCapsule == null) {
            return;
        }

        // TUBIO: users can switch the tab bar off (Settings > Appearance). The sidebar (LEFT / BACK) still has every section.
        if (MainUIData.instance(getContext()).isUiTweakEnabled(MainUIData.UI_TWEAK_HIDE_TAB_BAR)) {
            mCapsule.setVisibility(View.GONE);
            mCapsule = null;
            return;
        }

        mCapsule.setListener(new TubioTabCapsule.Listener() {
            @Override
            public void onTabSelected(int sectionId) {
                int index = indexOf(sectionId);
                if (index != getSelectedPosition()) {
                    selectSection(index, false);
                }
            }

            @Override
            public void onMusic() {
                com.liskovsoft.smartyoutubetv2.common.utils.TubioMusicLauncher.launch(getContext());
            }

            @Override
            public void onSearch() {
                SearchPresenter.instance(getContext()).startSearch(null);
            }
        });

        mCapsule.setHiddenBySidebar(isShowingHeaders());
        refreshCapsule();
    }

    private void refreshCapsule() {
        if (mCapsule == null || mSectionRowAdapter == null) {
            return;
        }

        List<TubioTabCapsule.Tab> tabs = new ArrayList<>();

        for (Object item : mSectionRowAdapter.unmodifiableList()) {
            if (tabs.size() >= MAX_CAPSULE_TABS) {
                break;
            }

            if (!(item instanceof PageRow) || !(((PageRow) item).getHeaderItem() instanceof SectionHeaderItem)) {
                continue;
            }

            BrowseSection section = ((SectionHeaderItem) ((PageRow) item).getHeaderItem()).getSection();

            if (section.isDefault() && section.getType() != BrowseSection.TYPE_ERROR && section.getId() != MediaGroup.TYPE_SETTINGS) {
                tabs.add(new TubioTabCapsule.Tab(section.getId(), section.getTitle()));
            }
        }

        mCapsule.setTabs(tabs);
        mCapsule.setActiveId(getSelectedHeaderId());
    }

    @Override
    public void onActivityCreated(Bundle savedInstanceState) {
        super.onActivityCreated(savedInstanceState);

        setupEventListeners();

        prepareEntranceTransition();

        mBrowsePresenter.onViewInitialized();

        // Restore state after crash
        mCrashRestorer.restoreHeader((idx, video) -> {
            selectSection(idx, true);
            selectSectionItem(video);
        });
        mCrashRestorer.restorePlayback();
    }

    @Override
    public HeadersSupportFragment onCreateHeadersSupportFragment() {
        return new ExtendedHeadersSupportFragment();
    }

    private void setupEventListeners() {
        getHeadersSupportFragment().setOnHeaderClickedListener(
                (viewHolder, row) -> {
                    long headerId = row.getHeaderItem().getId();
                    int newPosition = indexOf(headerId);

                    if (getHeadersSupportFragment().getSelectedPosition() != newPosition) {
                        // touch screen support
                        getHeadersSupportFragment().setSelectedPosition(newPosition);
                    } else {
                        // update section when clicked or pressed
                        mBrowsePresenter.onSectionFocused((int) headerId);
                        startHeadersTransitionSafe(false);
                    }
                }
        );

        ((ExtendedHeadersSupportFragment) getHeadersSupportFragment()).setOnHeaderLongPressedListener(
                (viewHolder, row) -> {
                    long headerId = row.getHeaderItem().getId();

                    mBrowsePresenter.onSectionLongPressed((int) headerId);
                }
        );

        setOnSearchClickedListener(view -> SearchPresenter.instance(getContext()).startSearch(null));

        // TUBIO: sidebar slide in/out. The hero text hides while the sidebar floats over it, and the sidebar's
        // profile/search rows (outside the leanback list) must not be focusable while the panel is slid away.
        setBrowseTransitionListener(new BrowseTransitionListener() {
            @Override
            public void onHeadersTransitionStart(boolean withHeaders) {
                if (withHeaders) {
                    setSidebarRowsFocusable(true);
                }
                if (mSpotlight != null) {
                    mSpotlight.setSidebarShowing(withHeaders);
                }
                if (mCapsule != null) {
                    mCapsule.setHiddenBySidebar(withHeaders);
                }
            }

            @Override
            public void onHeadersTransitionStop(boolean withHeaders) {
                setSidebarRowsFocusable(withHeaders);
            }
        });
    }

    private void setSidebarRowsFocusable(boolean focusable) {
        if (getHeadersSupportFragment() instanceof ExtendedHeadersSupportFragment) {
            ((ExtendedHeadersSupportFragment) getHeadersSupportFragment()).setSidebarRowsFocusable(focusable);
        }
    }

    @Override
    public void onSpotlightVideo(Video video, boolean firstRow) {
        if (mSpotlight != null) {
            mSpotlight.setVideo(video, firstRow);
        }
    }

    private void setupFragmentFactory() {
        mSectionFragmentFactory = new BrowseSectionFragmentFactory(
                (row) -> {
                    focusOnContentIfNeeded();
                    mBrowsePresenter.onSectionFocused(getSelectedHeaderId());
                }
        );

        // TUBIO: the hero is for video rows and single video grids. Shorts (portrait art), Settings/More grids, the two-pane
        // uploads grid and error pages stay plain. Every section change clears the previous art.
        mSectionFragmentFactory.setOnSectionTypeListener(type -> {
            if (mSpotlight != null) {
                mSpotlight.setActive(type == BrowseSection.TYPE_ROW
                        || type == BrowseSection.TYPE_GRID);
                mSpotlight.setSidebarShowing(isShowingHeaders());
            }
            if (mCapsule != null) {
                mCapsule.setActiveId(getSelectedHeaderId());
            }
        });

        getMainFragmentRegistry().registerFragment(PageRow.class, mSectionFragmentFactory);
    }

    private int indexOf(long headerId) {
        for (int i = 0; i < mSectionRowAdapter.size(); i++) {
            PageRow row = (PageRow) mSectionRowAdapter.get(i);
            HeaderItem header = row.getHeaderItem();
            if (header.getId() == headerId) {
                return i;
            }
        }

        return 0;
    }

    private void setupAdapter() {
        // Map category results from the database to ListRow objects.
        // This Adapter is used to render the MainFragment sidebar labels.
        mSectionRowAdapter = new ArrayObjectAdapter(new ListRowPresenter());
        setAdapter(mSectionRowAdapter);

        // TUBIO: keep the tab capsule in sync with the section list
        mSectionRowAdapter.registerObserver(new ObjectAdapter.DataObserver() {
            @Override
            public void onChanged() {
                refreshCapsule();
            }

            @Override
            public void onItemRangeInserted(int positionStart, int itemCount) {
                refreshCapsule();
            }

            @Override
            public void onItemRangeRemoved(int positionStart, int itemCount) {
                refreshCapsule();
            }
        });
    }

    private void setupUi() {
        if (getContext() == null) {
            return;
        }

        setHeadersState(HEADERS_ENABLED);
        setHeadersTransitionOnBackEnabled(true);

        updateBadge();

        // This title replaces badge in case one is null
        //setTitle(getString(R.string.browse_title));

        // TUBIO: the sidebar is a floating glass panel (lb_headers_fragment.xml). A brand color would paint a solid
        // rectangle on the headers grid (setBrandColor -> VerticalGridView.setBackgroundColor), so never use one,
        // whatever the color scheme says.
        setBrandColor(Color.TRANSPARENT);

        // Title orbs are glass circles (see NavigateTitleView). The color only matters for the fallback orb background.
        setSearchAffordanceColor(ContextCompat.getColor(getContext(), R.color.tubio_glass_fill_light));

        setHeaderPresenterSelector(new PresenterSelector() {
            private final Map<Integer, Presenter> mPresenterMap = new HashMap<>();

            @Override
            public Presenter getPresenter(Object o) {
                Presenter presenter = mPresenterMap.get(o.hashCode());

                if (presenter == null) {
                    presenter = new IconHeaderItemPresenter(getHeaderResId(o), getIconUrl(o), BrowseFragment.this::isFirstPinnedHeader);
                    mPresenterMap.put(o.hashCode(), presenter);
                }

                return presenter;
            }

            private int getHeaderResId(Object o) {
                if (o instanceof PageRow) {
                    return ((SectionHeaderItem) ((PageRow) o).getHeaderItem()).getResId();
                }

                return -1;
            }

            private String getIconUrl(Object o) {
                if (o instanceof PageRow) {
                    return ((SectionHeaderItem) ((PageRow) o).getHeaderItem()).getIconUrl();
                }

                return null;
            }
        });
    }

    /**
     * TUBIO: first user-pinned channel/playlist gets a dimmed "Channels & Playlists" group label in the sidebar
     */
    private boolean isFirstPinnedHeader(Object row) {
        int index = mSectionRowAdapter.indexOf(row);

        if (index < 0 || !isPinnedHeader(row)) {
            return false;
        }

        return index == 0 || !isPinnedHeader(mSectionRowAdapter.get(index - 1));
    }

    private boolean isPinnedHeader(Object row) {
        if (!(row instanceof PageRow) || !(((PageRow) row).getHeaderItem() instanceof SectionHeaderItem)) {
            return false;
        }

        BrowseSection section = ((SectionHeaderItem) ((PageRow) row).getHeaderItem()).getSection();

        return !section.isDefault() && section.getType() != BrowseSection.TYPE_ERROR;
    }

    private void refreshGroupLabels() {
        if (mSectionRowAdapter.size() > 0) {
            mSectionRowAdapter.notifyArrayItemRangeChanged(0, mSectionRowAdapter.size());
        }
    }

    private int getSelectedHeaderId() {
        if (getSelectedPosition() < 0 || getSelectedPosition() >= mSectionRowAdapter.size()) {
            return -1;
        }

        return (int) ((PageRow) mSectionRowAdapter.get(getSelectedPosition())).getHeaderItem().getId();
    }
    
    public void updateErrorIfEmpty(ErrorFragmentData data) {
        mHandler.postDelayed(() -> showErrorIfEmpty(data), 500); // need delay because header may be not updated
    }

    @Override
    public void showError(ErrorFragmentData data) {
        replaceMainFragment(new ErrorDialogFragment(data));
    }

    private void showErrorIfEmpty(ErrorFragmentData data) {
        if (isEmpty()) {
            replaceMainFragment(new ErrorDialogFragment(data));
        }
    }

    private void replaceMainFragment(Fragment fragment) {
        //Object mainFragment = Helpers.getField(this,"mMainFragment");
        Fragment mainFragment = getMainFragment();

        if (mainFragment != null && fragment != null && mainFragment != fragment) {
            Helpers.setField(this, "mMainFragment", fragment);

            FragmentTransaction ft = getChildFragmentManager().beginTransaction();
            ft.replace(R.id.scale_frame, fragment);
            //mFocusOnContent = !isShowingHeaders(); // Fix focus lost when error fragment shown and sidebar is hidden
            mFocusOnContent = hasFocus(); // Maintain focus
            ft.runOnCommit(this::focusOnContentIfNeeded);
            ft.commitAllowingStateLoss(); // FIX: "Can not perform this action after onSaveInstanceState"
        }
    }

    @Override
    public void addSection(int index, BrowseSection section) {
        if (section == null) {
            return;
        }

        if (mSections.get(section.getId()) != null && (index == -1 || indexOf(section.getId()) == index)) {
            return;
        }

        removeSection(section);

        mSections.put(section.getId(), section);
        createHeader(index, section);
    }

    @Override
    public void removeSection(BrowseSection section) {
        if (section == null) {
            return;
        }

        mSections.remove(section.getId());
        removeHeader(section);
    }

    @Override
    public void removeAllSections() {
        mSections.clear();
        mSectionRowAdapter.clear();
    }

    @Override
    public void updateSection(VideoGroup group) {
        restoreMainFragment();

        mSectionFragmentFactory.updateCurrentFragment(group);

        fixInvisibleSearchOrb();
    }

    @Override
    public void updateSection(SettingsGroup group) {
        restoreMainFragment();

        mSectionFragmentFactory.updateCurrentFragment(group);
    }

    @Override
    public void selectSection(int index, boolean focusOnContent) {
        if (index >= 0 && mSectionRowAdapter.size() > 0) {
            mFocusOnContent = focusOnContent; // focus after header transition

            // Fix refresh current section
            if (getSelectedPosition() == index) {
                // update section manually
                // headers transition event not fired on the same index
                focusOnContentIfNeeded();
                mBrowsePresenter.onSectionFocused(getSelectedHeaderId());
            }

            // Need select again if current header is removed previously (can't check for it right now)
            // Fallback to the last section if index above size
            setSelectedPosition(index < mSectionRowAdapter.size() ? index : mSectionRowAdapter.size() - 1, false);
        }
    }

    @Override
    public void focusOnContent() {
        startHeadersTransitionSafe(false);
        if (getMainFragment() != null && getMainFragment().getView() != null) {
            getMainFragment().getView().requestFocus();
        }
    }

    /**
     * Usually called after header transition or fragment transaction
     */
    private void focusOnContentIfNeeded() {
        if (mFocusOnContent) {
            focusOnContent();
            mFocusOnContent = false;
        }
    }

    private boolean hasFocus() {
        if (getMainFragment() == null || getMainFragment().getView() == null) {
            return false;
        }

        return getMainFragment().getView().hasFocus();
    }

    @Override
    public void selectSectionItem(int index) {
        if (index >= 0) {
            mSectionFragmentFactory.setCurrentFragmentItemIndex(index);
        }
    }

    @Override
    public void selectSectionItem(Video item) {
        if (item != null) {
            mSectionFragmentFactory.selectCurrentFragmentItem(item);
        }
    }

    /**
     * Fix: IllegalStateException: "Can not perform this action after onSaveInstanceState"
     */
    private void startHeadersTransitionSafe(boolean withHeaders) {
        // Fix: IllegalStateException: "Can not perform this action after onSaveInstanceState"
        if (!Utils.checkActivity(getActivity())) {
            return;
        }

        try {
            startHeadersTransition(withHeaders);
        } catch (IllegalStateException e) {
            // NOP
        }
    }

    /**
     * Restore after the error fragment
     */
    private void restoreMainFragment() {
        Fragment currentFragment = mSectionFragmentFactory.getCurrentFragment();

        if (currentFragment != null) {
            replaceMainFragment(currentFragment);
        }
    }

    private void createHeader(int index, BrowseSection header) {
        HeaderItem headerItem = new SectionHeaderItem(header);

        PageRow pageRow = new PageRow(headerItem);
        if (index == -1 || mSectionRowAdapter.size() < index) {
            mSectionRowAdapter.add(pageRow); // add to the end
        } else {
            mSectionRowAdapter.add(index, pageRow);
        }

        if (!header.isDefault()) {
            refreshGroupLabels(); // pinned item: group label may have moved
        }
    }

    private void removeHeader(BrowseSection header) {
        Object foundHeader = null;

        for (Object item : mSectionRowAdapter.unmodifiableList()) {
            if (((PageRow) item).getHeaderItem().getId() == header.getId()) {
                foundHeader = item;
                break;
            }
        }

        if (foundHeader != null) {
            mSectionRowAdapter.remove(foundHeader);
            refreshGroupLabels();
        }
    }

    @Override
    public void clearSection(BrowseSection section) {
        mSectionFragmentFactory.clearCurrentFragment();
    }

    @Override
    public void onDestroyView() {
        mSectionFragmentFactory.cleanup();

        super.onDestroyView();
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        mBrowsePresenter.onViewDestroyed();
    }

    @Override
    public void onPause() {
        super.onPause();

        if (!mIsFragmentCreated) {
            mBrowsePresenter.onViewPaused();
        }
    }

    @Override
    public void onResume() {
        super.onResume();

        if (!mIsFragmentCreated) {
            mBrowsePresenter.onViewResumed();
        }

        mIsFragmentCreated = false;
    }

    /**
     * Fix suddenly invisible search orb<br/>
     * Could happen on topmost category when the page partially scrolled<br/>
     * More info: {@link TitleHelper}
     */
    private void fixInvisibleSearchOrb() {
        if (isShowingTitle() && getTitleView() != null && getTitleView().getVisibility() != View.VISIBLE) {
            getTitleView().setVisibility(View.VISIBLE);
        }
    }

    @Override
    public void showProgressBar(boolean show) {
        Runnable callback;

        if (show) {
            callback = mProgressBarManager::show;
        } else {
            callback = mProgressBarManager::hide;
        }

        // Essential. Need to run on the main thread.
        new Handler(Looper.getMainLooper()).post(callback);
    }

    @Override
    public boolean isProgressBarShowing() {
        return mProgressBarManager.isShowing();
    }

    @Override
    public boolean isEmpty() {
        return mSectionFragmentFactory == null || mSectionFragmentFactory.isEmpty();
    }

    @Override
    public void updateBadge() {
        if (getContext() == null) {
            return;
        }

        SplashPresenter splashPresenter = SplashPresenter.instance(getContext());

        if (splashPresenter == null) {
            return;
        }

        int appLogoRes = Helpers.getThemeAttr(getContext(), R.attr.appLogo);

        Drawable bridgeIcon = Utils.getDrawable(getContext(), splashPresenter.getBridgePackageName(), "app_icon");

        // TUBIO: the logo can be switched off in Settings > Appearance. A transparent badge keeps the title text hidden.
        if (MainUIData.instance(getContext()).isUiTweakEnabled(MainUIData.UI_TWEAK_HIDE_LOGO)) {
            setBadgeDrawable(new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));
            return;
        }

        // Top right corner logo. TUBIO: big wordmark on every theme (some color schemes have no logo attr)
        setBadgeDrawable(bridgeIcon != null ? bridgeIcon : ContextCompat.getDrawable(getContext(), appLogoRes > 0 ? appLogoRes : R.drawable.selka_mark));
    }
}
