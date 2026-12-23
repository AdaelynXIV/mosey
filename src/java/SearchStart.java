package org.chromium.chrome.browser.search_app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.text.InputType;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.widget.PopupMenu;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import org.chromium.base.Callback;
import org.chromium.base.ContextUtils;
import org.chromium.chrome.R;
import org.chromium.chrome.browser.app.ChromeActivity;
import org.chromium.chrome.browser.ntp_customization.NtpCustomizationConfigManager;
import org.chromium.chrome.browser.ntp_customization.NtpCustomizationUtils;
import org.chromium.chrome.browser.ntp_customization.NtpCustomizationUtils.NtpBackgroundType;
import org.chromium.chrome.browser.ntp_customization.theme_sync.data.NtpBackgroundDataUploadImage;
import org.chromium.chrome.browser.ntp_customization.theme_sync.data.PlatformType;
import org.chromium.chrome.browser.profiles.ProfileManager;
import org.chromium.chrome.browser.tab.Tab;
import org.chromium.components.browser_ui.styles.SemanticColorUtils;
import org.chromium.components.favicon.LargeIconBridge;
import org.chromium.content_public.browser.LoadUrlParams;
import org.chromium.url.GURL;

/** The start page's own parts: the mark, the sites you pinned and the picture behind it all. */
public class SearchStart extends LinearLayout {
    static final String LOGO = "start_logo";
    private static final String PINS = "start_pins";
    private static final int COLUMNS = 4;

    // Goes up with every change, so that an open start page knows to draw itself again.
    private static int sVersion;

    private int mShown = -1;
    private LargeIconBridge mIcons;

    public SearchStart(Context context, AttributeSet attributes) {
        super(context, attributes);
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER_HORIZONTAL);
    }

    // ---- What's saved ----

    private static SharedPreferences prefs() {
        return ContextUtils.getApplicationContext().getSharedPreferences("search_look", 0);
    }

    static boolean shows(String part) {
        return prefs().getBoolean(part, true);
    }

    static void setShows(String part, boolean on) {
        prefs().edit().putBoolean(part, on).apply();
        sVersion++;
    }

    static JSONArray pins() {
        try {
            return new JSONArray(prefs().getString(PINS, "[]"));
        } catch (JSONException e) {
            return new JSONArray();
        }
    }

    private static void setPins(JSONArray pins) {
        prefs().edit().putString(PINS, pins.toString()).apply();
        sVersion++;
    }

    private static int find(JSONArray pins, String url) {
        for (int i = 0; i < pins.length(); i++) {
            JSONObject pin = pins.optJSONObject(i);
            if (pin != null && pin.optString("url").equals(url)) return i;
        }
        return -1;
    }

    static boolean isPinned(String url) {
        return find(pins(), url) >= 0;
    }

    static void pin(String name, String url) {
        JSONArray pins = pins();
        if (find(pins, url) >= 0) return;
        try {
            pins.put(new JSONObject().put("name", name).put("url", url));
        } catch (JSONException e) {
            return;
        }
        setPins(pins);
    }

    static void unpin(String url) {
        JSONArray pins = pins();
        int at = find(pins, url);
        if (at < 0) return;
        pins.remove(at);
        setPins(pins);
    }

    private static void move(String url, int by) {
        JSONArray pins = pins();
        int at = find(pins, url);
        int to = at + by;
        if (at < 0 || to < 0 || to >= pins.length()) return;
        try {
            Object other = pins.get(to);
            pins.put(to, pins.get(at));
            pins.put(at, other);
        } catch (JSONException e) {
            return;
        }
        setPins(pins);
    }

    // ---- The picture ----

    static boolean hasPicture() {
        return NtpCustomizationConfigManager.getInstance().getBackgroundType()
                != NtpBackgroundType.DEFAULT;
    }

    static void removePicture() {
        NtpCustomizationConfigManager.getInstance()
                .onBackgroundDataChanged(ContextUtils.getApplicationContext(), null);
        sVersion++;
    }

    /** Puts a picture behind the start page. Says whether it worked. */
    static void setPicture(Context context, Uri from, Callback<Boolean> done) {
        NtpCustomizationUtils.getBitmapFromUriAsync(
                context,
                from,
                (bitmap, hash) -> {
                    if (bitmap == null) {
                        done.onResult(false);
                        return;
                    }
                    NtpCustomizationConfigManager.getInstance()
                            .onBackgroundDataChanged(
                                    ContextUtils.getApplicationContext(),
                                    new NtpBackgroundDataUploadImage(
                                            PlatformType.ANDROID,
                                            NtpCustomizationUtils.getDefaultBackgroundImageInfo(
                                                    context, bitmap),
                                            bitmap,
                                            /* primaryColor= */ null,
                                            hash));
                    sVersion++;
                    done.onResult(true);
                });
    }

    // ---- Showing it ----

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        // The rest of the page is still being put together.
        post(this::refresh);
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (mIcons != null) mIcons.destroy();
        mIcons = null;
        mShown = -1;
    }

    @Override
    public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused && mShown != sVersion) refresh();
    }

    private void refresh() {
        mShown = sVersion;
        removeAllViews();
        if (shows(LOGO)) {
            ImageView mark = new ImageView(getContext());
            mark.setImageResource(R.drawable.search_mark);
            mark.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            LayoutParams place = new LayoutParams(px(72), px(60));
            place.topMargin = px(72);
            addView(mark, place);
        } else {
            addView(new View(getContext()), new LayoutParams(1, px(24)));
        }
        // The search box sits between the mark and the pins, so the pins are in a view of their own.
        View pins = getParent() instanceof View page ? page.findViewWithTag("search_pins") : null;
        if (pins instanceof FrameLayout frame) fillPins(frame);
    }

    private void fillPins(FrameLayout frame) {
        frame.removeAllViews();
        JSONArray pins = pins();
        frame.setVisibility(pins.length() == 0 ? GONE : VISIBLE);
        if (pins.length() == 0) return;
        GridLayout grid = new GridLayout(getContext());
        grid.setColumnCount(COLUMNS);
        for (int i = 0; i < pins.length(); i++) {
            JSONObject pin = pins.optJSONObject(i);
            if (pin == null) continue;
            GridLayout.LayoutParams cell =
                    new GridLayout.LayoutParams(
                            GridLayout.spec(GridLayout.UNDEFINED),
                            GridLayout.spec(GridLayout.UNDEFINED, 1f));
            cell.width = 0;
            grid.addView(tile(pin.optString("name"), pin.optString("url")), cell);
        }
        // Keeps a short last row in line with the ones above.
        for (int i = pins.length(); i < COLUMNS; i++) {
            GridLayout.LayoutParams cell =
                    new GridLayout.LayoutParams(
                            GridLayout.spec(GridLayout.UNDEFINED),
                            GridLayout.spec(GridLayout.UNDEFINED, 1f));
            cell.width = 0;
            grid.addView(new View(getContext()), cell);
        }
        frame.addView(grid);
    }

    private View tile(String name, String url) {
        LinearLayout tile = new LinearLayout(getContext());
        tile.setOrientation(VERTICAL);
        tile.setGravity(Gravity.CENTER_HORIZONTAL);
        tile.setPadding(px(4), px(10), px(4), px(10));

        FrameLayout plate = new FrameLayout(getContext());
        GradientDrawable round = new GradientDrawable();
        round.setShape(GradientDrawable.OVAL);
        round.setColor(SemanticColorUtils.getColorSurfaceContainerHighest(getContext()));
        plate.setBackground(round);
        TextView letter = new TextView(getContext());
        letter.setText(name.isEmpty() ? "?" : name.substring(0, 1).toUpperCase());
        letter.setTextSize(20);
        letter.setTextColor(SemanticColorUtils.getDefaultTextColor(getContext()));
        letter.setGravity(Gravity.CENTER);
        plate.addView(letter, new FrameLayout.LayoutParams(px(48), px(48)));
        ImageView icon = new ImageView(getContext());
        plate.addView(icon, new FrameLayout.LayoutParams(px(24), px(24), Gravity.CENTER));
        tile.addView(plate, new LayoutParams(px(48), px(48)));

        TextView label = new TextView(getContext());
        label.setText(name);
        label.setTextSize(12);
        if (hasPicture()) {
            label.setTextColor(Color.WHITE);
            label.setShadowLayer(px(3), 0, 0, Color.BLACK);
        } else {
            label.setTextColor(SemanticColorUtils.getDefaultTextColor(getContext()));
        }
        label.setSingleLine();
        label.setEllipsize(TextUtils.TruncateAt.END);
        label.setGravity(Gravity.CENTER);
        label.setPadding(0, px(6), 0, 0);
        tile.addView(label, new LayoutParams(-1, -2));

        if (mIcons == null) mIcons = new LargeIconBridge(ProfileManager.getLastUsedRegularProfile());
        mIcons.getLargeIconForUrl(
                new GURL(url),
                px(24),
                (bitmap, fallback, isDefault, type) -> {
                    if (bitmap == null) return;
                    icon.setImageBitmap(bitmap);
                    letter.setVisibility(GONE);
                });

        tile.setOnClickListener(
                v -> {
                    Activity activity = ContextUtils.activityFromContext(getContext());
                    Tab tab =
                            activity instanceof ChromeActivity chrome
                                    ? chrome.getActivityTab()
                                    : null;
                    if (tab != null) tab.loadUrl(new LoadUrlParams(url));
                });
        tile.setOnLongClickListener(
                v -> {
                    PopupMenu menu = new PopupMenu(getContext(), tile);
                    menu.getMenu().add(0, 1, 0, "Move left");
                    menu.getMenu().add(0, 2, 0, "Move right");
                    menu.getMenu().add(0, 3, 0, "Remove");
                    menu.setOnMenuItemClickListener(
                            item -> {
                                if (item.getItemId() == 3) {
                                    unpin(url);
                                } else {
                                    move(url, item.getItemId() == 1 ? -1 : 1);
                                }
                                refresh();
                                return true;
                            });
                    menu.show();
                    return true;
                });
        return tile;
    }

    /** Asks for a site to pin. */
    static void add(Context context, Runnable done) {
        LinearLayout form = new LinearLayout(context);
        form.setOrientation(VERTICAL);
        int side = Math.round(24 * context.getResources().getDisplayMetrics().density);
        form.setPadding(side, side / 3, side, 0);
        EditText name = new EditText(context);
        name.setHint("Name");
        name.setSingleLine();
        EditText url = new EditText(context);
        url.setHint("Address");
        url.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        url.setSingleLine();
        form.addView(name);
        form.addView(url);
        AlertDialog dialog =
                new AlertDialog.Builder(context, R.style.ThemeOverlay_BrowserUI_AlertDialog)
                        .setTitle("Pin a site")
                        .setView(form)
                        .setPositiveButton("Pin", null)
                        .setNegativeButton("Cancel", null)
                        .show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(
                        v -> {
                            String address = url.getText().toString().trim();
                            if (!address.contains("://")) address = "https://" + address;
                            String host = Uri.parse(address).getHost();
                            if (host == null || !host.contains(".") || address.contains(" ")) {
                                url.setError("Use a web address, such as example.com");
                                return;
                            }
                            String title = name.getText().toString().trim();
                            pin(title.isEmpty() ? SearchLinks.bare(host) : title, address);
                            dialog.dismiss();
                            done.run();
                        });
    }

    private int px(int dp) {
        return Math.round(dp * getResources().getDisplayMetrics().density);
    }
}
