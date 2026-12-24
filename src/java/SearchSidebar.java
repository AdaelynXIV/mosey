package org.chromium.chrome.browser.search_app;

import android.app.Dialog;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.json.JSONArray;
import org.json.JSONObject;

import org.chromium.base.ContextUtils;
import org.chromium.base.Token;
import org.chromium.chrome.R;
import org.chromium.chrome.browser.ChromeTabbedActivity;
import org.chromium.chrome.browser.tab.Tab;
import org.chromium.chrome.browser.tab.TabSelectionType;
import org.chromium.chrome.browser.tabmodel.TabClosureParams;
import org.chromium.chrome.browser.tabmodel.TabGroupTitleUtils;
import org.chromium.chrome.browser.tabmodel.TabModel;
import org.chromium.chrome.browser.tabmodel.TabModelObserver;
import org.chromium.components.browser_ui.styles.SemanticColorUtils;
import org.chromium.components.favicon.LargeIconBridge;
import org.chromium.components.tab_groups.TabGroupColorPickerUtils;
import org.chromium.content_public.browser.LoadUrlParams;
import org.chromium.url.GURL;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Your pinned sites and open tabs in a glass panel at the side. */
public class SearchSidebar {
    private final ChromeTabbedActivity mActivity;
    private final TabModel mTabs;
    private final Dialog mDialog;
    private final boolean mDark;
    private final boolean mIncognito;
    private final int mText;
    private final int mSoft;
    private final LargeIconBridge mIcons;
    private final Rows mRows = new Rows();
    private final Runnable mAllTabs;
    private RecyclerView mList;

    private final TabModelObserver mObserver =
            new TabModelObserver() {
                @Override
                public void onTabClosePending(List<Tab> tabs, boolean all, int source) {
                    later();
                }

                @Override
                public void onTabCloseUndone(List<Tab> tabs, boolean all) {
                    later();
                }

                @Override
                public void tabRemoved(Tab tab) {
                    later();
                }
            };

    static boolean on() {
        return prefs().getBoolean("sidebar", true);
    }

    static void setOn(boolean on) {
        prefs().edit().putBoolean("sidebar", on).apply();
    }

    private static SharedPreferences prefs() {
        return ContextUtils.getApplicationContext().getSharedPreferences("search_look", 0);
    }

    /**
     * Opens the sidebar, unless you'd rather have the grid of tabs.
     *
     * @param allTabs Opens the grid.
     * @return Whether it opened.
     */
    public static boolean open(ChromeTabbedActivity activity, Runnable allTabs) {
        if (!on() || activity.isInOverviewMode() || activity.isFinishing()) return false;
        TabModel tabs = activity.getCurrentTabModel();
        if (tabs == null || tabs.getProfile() == null) return false;
        new SearchSidebar(activity, tabs, allTabs).show();
        return true;
    }

    private SearchSidebar(ChromeTabbedActivity activity, TabModel tabs, Runnable allTabs) {
        mActivity = activity;
        mTabs = tabs;
        mAllTabs = allTabs;
        mIncognito = tabs.isIncognito();
        mDark = mIncognito || SearchFrame.isDark(activity);
        mText =
                mIncognito
                        ? Color.WHITE
                        : SemanticColorUtils.getDefaultTextColor(activity);
        mSoft = ColorUtils.setAlphaComponent(mText, 0xB0);
        mIcons = new LargeIconBridge(tabs.getProfile());
        mDialog = new Dialog(activity);
        mDialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
    }

    private void show() {
        LinearLayout page =
                new LinearLayout(mActivity) {
                    // A swipe towards the edge puts the panel away, wherever it starts.
                    private final GestureDetector mSwipe =
                            new GestureDetector(
                                    mActivity,
                                    new GestureDetector.SimpleOnGestureListener() {
                                        @Override
                                        public boolean onFling(
                                                MotionEvent from, MotionEvent to, float x, float y) {
                                            if (x > -900 || Math.abs(x) < 2 * Math.abs(y)) {
                                                return false;
                                            }
                                            mDialog.dismiss();
                                            return true;
                                        }
                                    });

                    @Override
                    public boolean dispatchTouchEvent(MotionEvent event) {
                        if (mSwipe.onTouchEvent(event)) return true;
                        return super.dispatchTouchEvent(event);
                    }
                };
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(px(10), px(12), px(10), px(8));

        page.addView(address(), new LinearLayout.LayoutParams(-1, px(48)));
        if (!mIncognito) pins(page);

        mList = new RecyclerView(mActivity);
        mList.setLayoutManager(new LinearLayoutManager(mActivity));
        mList.setAdapter(mRows);
        mList.setClipToPadding(false);
        mList.setPadding(0, px(6), 0, px(6));
        page.addView(mList, new LinearLayout.LayoutParams(-1, 0, 1));
        page.addView(actions(), new LinearLayout.LayoutParams(-1, px(52)));

        mDialog.setContentView(page);
        Window window = mDialog.getWindow();
        SearchFrame.glass(window, mIncognito, 22);
        place(window);
        mTabs.addObserver(mObserver);
        mDialog.setOnDismissListener(
                d -> {
                    mTabs.removeObserver(mObserver);
                    mIcons.destroy();
                });
        fill();
        int now = mRows.selected();
        if (now > 3) mList.scrollToPosition(now - 3);
        mDialog.show();
    }

    /** Floats with a small gap on every side, clear of the status bar and the gesture bar. */
    private void place(Window window) {
        View screen = mActivity.getWindow().getDecorView();
        int top = 0;
        int bottom = 0;
        int left = 0;
        WindowInsets insets = screen.getRootWindowInsets();
        if (insets != null) {
            top = insets.getStableInsetTop();
            bottom = insets.getStableInsetBottom();
            left = insets.getStableInsetLeft();
        }
        int gap = px(8);
        WindowManager.LayoutParams place = window.getAttributes();
        place.gravity = Gravity.TOP | Gravity.LEFT;
        place.width = Math.min(px(340), Math.round(screen.getWidth() * 0.84f));
        place.height = screen.getHeight() - top - bottom - 2 * gap;
        place.x = left + gap;
        // Windows start below the status bar by themselves.
        place.y = gap;
        place.dimAmount = mDark ? 0.35f : 0.18f;
        place.windowAnimations = R.style.Search_Side;
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        window.setAttributes(place);
    }

    // ---- Parts ----

    /** Where you are. Tap it to go somewhere else. */
    private View address() {
        Tab tab = mTabs.getCurrentTabSupplier().get();
        GURL url = tab == null || tab.isNativePage() ? null : tab.getUrl();
        String host = url == null ? "" : SearchLinks.bare(url.getHost());
        TextView view = words(host.isEmpty() ? "Search or type an address" : host, 15);
        view.setTextColor(host.isEmpty() ? mSoft : mText);
        view.setGravity(Gravity.CENTER_VERTICAL);
        view.setPadding(px(14), 0, px(14), 0);
        view.setBackground(plate(14, mDark ? 0x24 : 0x8C));
        view.setOnClickListener(
                v -> {
                    mDialog.dismiss();
                    mActivity.onMenuOrKeyboardAction(R.id.focus_url_bar, false, null, null);
                });
        return view;
    }

    private void pins(LinearLayout page) {
        JSONArray pins = SearchStart.pins();
        int count = Math.min(pins.length(), 8);
        if (count == 0) return;
        int columns = 4;
        LinearLayout row = null;
        for (int i = 0; i < (count + columns - 1) / columns * columns; i++) {
            if (i % columns == 0) {
                row = new LinearLayout(mActivity);
                LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(-1, px(48));
                at.topMargin = px(8);
                page.addView(row, at);
            }
            FrameLayout tile = new FrameLayout(mActivity);
            LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(0, -1, 1);
            if (i % columns > 0) at.setMarginStart(px(8));
            row.addView(tile, at);
            JSONObject pin = i < count ? pins.optJSONObject(i) : null;
            if (pin == null) continue;
            String url = pin.optString("url");
            tile.setBackground(plate(14, mDark ? 0x24 : 0x8C));
            tile.setContentDescription(pin.optString("name"));
            ImageView icon = new ImageView(mActivity);
            tile.addView(icon, new FrameLayout.LayoutParams(px(22), px(22), Gravity.CENTER));
            icon(icon, new GURL(url), pin.optString("name"));
            tile.setOnClickListener(
                    v -> {
                        mDialog.dismiss();
                        Tab tab = mActivity.getActivityTab();
                        if (tab != null) tab.loadUrl(new LoadUrlParams(url));
                    });
        }
    }

    private View actions() {
        LinearLayout row = new LinearLayout(mActivity);
        row.setGravity(Gravity.CENTER_VERTICAL);
        action(row, R.drawable.ic_history_24dp, "History", R.id.open_history_menu_id);
        action(row, R.drawable.ic_star_24dp, "Bookmarks", R.id.all_bookmarks_menu_id);
        action(row, R.drawable.ic_file_download_24dp, "Downloads", R.id.downloads_menu_id);
        View all = action(row, R.drawable.ic_grid_view_24dp, "All tabs in a grid", 0);
        all.setOnClickListener(
                v -> {
                    mDialog.dismiss();
                    mAllTabs.run();
                });
        action(row, R.drawable.settings_cog, "Settings", R.id.preferences_id);
        return row;
    }

    private View action(LinearLayout row, int picture, String meaning, int does) {
        ImageView view = new ImageView(mActivity);
        view.setImageResource(picture);
        view.setImageTintList(ColorStateList.valueOf(mText));
        view.setScaleType(ImageView.ScaleType.CENTER);
        view.setContentDescription(meaning);
        view.setBackground(plate(14, 0));
        if (does != 0) {
            view.setOnClickListener(
                    v -> {
                        mDialog.dismiss();
                        mActivity.onMenuOrKeyboardAction(does, false, null, null);
                    });
        }
        row.addView(view, new LinearLayout.LayoutParams(0, px(48), 1));
        return view;
    }

    // ---- Tabs ----

    private static final int NEW = 0;
    private static final int GROUP = 1;
    private static final int TAB = 2;

    private static class Row {
        final int mKind;
        final Tab mTab;
        final Token mGroup;

        Row(int kind, Tab tab, Token group) {
            mKind = kind;
            mTab = tab;
            mGroup = group;
        }
    }

    private void later() {
        // The list of tabs changes after this is told.
        if (mList != null) mList.post(this::fill);
    }

    private void fill() {
        List<Row> rows = new ArrayList<>();
        Set<Token> seen = new HashSet<>();
        rows.add(new Row(NEW, null, null));
        for (int i = 0; i < mTabs.getCount(); i++) {
            Tab tab = mTabs.getTabAt(i);
            if (tab == null || tab.isClosing()) continue;
            Token group = tab.getTabGroupId();
            if (group != null && seen.add(group)) rows.add(new Row(GROUP, tab, group));
            if (group != null && mTabs.getTabGroupCollapsed(group)) continue;
            rows.add(new Row(TAB, tab, group));
        }
        mRows.set(rows);
    }

    private static class Holder extends RecyclerView.ViewHolder {
        final ImageView mIcon;
        final TextView mTitle;
        final ImageView mEnd;
        // Icons come in late, and the row may be for another tab by then.
        Object mFor;

        Holder(LinearLayout row, ImageView icon, TextView title, ImageView end) {
            super(row);
            mIcon = icon;
            mTitle = title;
            mEnd = end;
        }
    }

    private class Rows extends RecyclerView.Adapter<Holder> {
        private List<Row> mAll = new ArrayList<>();

        void set(List<Row> rows) {
            mAll = rows;
            notifyDataSetChanged();
        }

        int selected() {
            for (int i = 0; i < mAll.size(); i++) {
                if (mAll.get(i).mKind == TAB && isNow(mAll.get(i).mTab)) return i;
            }
            return 0;
        }

        @Override
        public int getItemCount() {
            return mAll.size();
        }

        @Override
        public Holder onCreateViewHolder(ViewGroup parent, int kind) {
            LinearLayout row = new LinearLayout(mActivity);
            row.setGravity(Gravity.CENTER_VERTICAL);
            RecyclerView.LayoutParams at = new RecyclerView.LayoutParams(-1, px(48));
            at.bottomMargin = px(2);
            row.setLayoutParams(at);
            ImageView icon = new ImageView(mActivity);
            row.addView(icon, new LinearLayout.LayoutParams(px(20), px(20)));
            TextView title = words("", 15);
            title.setPadding(px(12), 0, px(4), 0);
            row.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
            ImageView end = new ImageView(mActivity);
            end.setScaleType(ImageView.ScaleType.CENTER);
            end.setImageTintList(ColorStateList.valueOf(mSoft));
            row.addView(end, new LinearLayout.LayoutParams(px(44), -1));
            return new Holder(row, icon, title, end);
        }

        @Override
        public void onBindViewHolder(Holder holder, int at) {
            Row row = mAll.get(at);
            View view = holder.itemView;
            holder.mFor = row;
            holder.mIcon.setImageTintList(null);
            holder.mTitle.setTypeface(Typeface.DEFAULT);
            holder.mEnd.setOnClickListener(null);
            holder.mEnd.setClickable(false);
            view.setOnLongClickListener(null);
            int start = row.mKind == TAB && row.mGroup != null ? 28 : 12;
            view.setPaddingRelative(px(start), 0, 0, 0);
            boolean now = row.mKind == TAB && isNow(row.mTab);
            view.setBackground(plate(12, now ? (mDark ? 0x38 : 0xD0) : 0));
            view.setSelected(now);

            if (row.mKind == NEW) {
                holder.mIcon.setImageResource(R.drawable.ic_add_24dp);
                holder.mIcon.setImageTintList(ColorStateList.valueOf(mText));
                holder.mTitle.setText("New tab");
                holder.mEnd.setVisibility(View.GONE);
                view.setOnClickListener(
                        v -> {
                            mDialog.dismiss();
                            mActivity.onMenuOrKeyboardAction(
                                    mIncognito
                                            ? R.id.new_incognito_tab_menu_id
                                            : R.id.new_tab_menu_id,
                                    false,
                                    null,
                                    null);
                        });
                return;
            }

            holder.mEnd.setVisibility(View.VISIBLE);
            if (row.mKind == GROUP) {
                boolean closed = mTabs.getTabGroupCollapsed(row.mGroup);
                String name =
                        TabGroupTitleUtils.getDisplayableTitle(mActivity, mTabs, row.mGroup);
                GradientDrawable dot = new GradientDrawable();
                dot.setShape(GradientDrawable.OVAL);
                dot.setColor(
                        TabGroupColorPickerUtils.getTabGroupColorPickerItemColor(
                                mActivity,
                                mTabs.getTabGroupColorWithFallback(row.mGroup),
                                mIncognito));
                holder.mIcon.setImageDrawable(dot);
                holder.mTitle.setText(name);
                holder.mTitle.setTypeface(Typeface.DEFAULT_BOLD);
                holder.mEnd.setImageResource(R.drawable.ic_expand_more_black_24dp);
                holder.mEnd.setRotation(closed ? -90 : 0);
                holder.mEnd.setContentDescription(null);
                view.setContentDescription(name + (closed ? ", closed group" : ", open group"));
                view.setOnClickListener(
                        v -> {
                            mTabs.setTabGroupCollapsed(row.mGroup, !closed);
                            fill();
                        });
                return;
            }

            Tab tab = row.mTab;
            String title = tab.getTitle();
            if (TextUtils.isEmpty(title)) title = tab.getUrl().getHost();
            view.setContentDescription(null);
            holder.mTitle.setText(title);
            holder.mEnd.setRotation(0);
            holder.mEnd.setImageResource(R.drawable.material_ic_close_24dp);
            holder.mEnd.setContentDescription("Close " + title);
            holder.mEnd.setOnClickListener(
                    v ->
                            mTabs.getTabRemover()
                                    .closeTabs(
                                            TabClosureParams.closeTab(tab).build(),
                                            /* allowDialog= */ false));
            holder.mIcon.setImageDrawable(null);
            if (tab.isNativePage()) {
                holder.mIcon.setImageResource(R.drawable.search_mark);
            } else {
                mIcons.getLargeIconForUrl(
                        tab.getUrl(),
                        px(20),
                        (bitmap, fallback, isDefault, type) -> {
                            if (holder.mFor != row) return;
                            if (bitmap != null) {
                                holder.mIcon.setImageBitmap(bitmap);
                            } else {
                                globe(holder.mIcon);
                            }
                        });
            }
            view.setOnClickListener(
                    v -> {
                        int index = mTabs.indexOf(tab);
                        if (index >= 0) mTabs.setIndex(index, TabSelectionType.FROM_USER);
                        mDialog.dismiss();
                    });
        }
    }

    private boolean isNow(Tab tab) {
        return tab == mTabs.getCurrentTabSupplier().get();
    }

    // ---- Drawing ----

    private void icon(ImageView view, GURL url, String name) {
        globe(view);
        mIcons.getLargeIconForUrl(
                url,
                px(22),
                (bitmap, fallback, isDefault, type) -> {
                    if (bitmap == null) return;
                    view.setImageTintList(null);
                    view.setImageBitmap(bitmap);
                });
    }

    private void globe(ImageView view) {
        view.setImageResource(R.drawable.ic_globe_24dp);
        view.setImageTintList(ColorStateList.valueOf(mSoft));
    }

    /** A lighter patch of glass that shows when you touch it. */
    private RippleDrawable plate(int corner, int strength) {
        GradientDrawable back = new GradientDrawable();
        back.setColor(ColorUtils.setAlphaComponent(Color.WHITE, strength));
        back.setCornerRadius(px(corner));
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(Color.WHITE);
        shape.setCornerRadius(px(corner));
        return new RippleDrawable(
                ColorStateList.valueOf(ColorUtils.setAlphaComponent(mText, 0x24)), back, shape);
    }

    private TextView words(String text, int size) {
        TextView view = new TextView(mActivity);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(mText);
        view.setSingleLine();
        view.setEllipsize(TextUtils.TruncateAt.END);
        return view;
    }

    private int px(int dp) {
        return SearchFrame.px(mActivity, dp);
    }
}
