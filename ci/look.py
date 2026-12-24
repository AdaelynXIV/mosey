"""The look: pages as cards in a coloured frame, and panels of glass."""
import re

SRC = "chrome/android/java/src/org/chromium/chrome/browser/"
FRAME = "org.chromium.chrome.browser.search_app.SearchFrame"


def edit(path, *changes):
    text = open(path).read()
    for old, new in changes:
        assert text.count(old) == 1, (path, text.count(old), old)
        text = text.replace(old, new)
    open(path, "w").write(text)


# ---- The colour of the frame ----
# Everything around the page takes it from here: toolbar, status bar, start page and address bar.
edit(
    "components/browser_ui/styles/android/java/src/org/chromium/components/browser_ui/styles/ChromeColors.java",
    (
        """                : MaterialColors.getColor(context, R.attr.colorSurface, TAG);
    }
""",
        """                : getFrameColor(context);
    }

    /** The theme's colour, soft in light mode and deep in dark mode. Black stays black. */
    private static @ColorInt int getFrameColor(Context context) {
        @ColorInt int surface = MaterialColors.getColor(context, R.attr.colorSurface, TAG);
        if (surface == android.graphics.Color.BLACK) return surface;
        @ColorInt
        int tint = MaterialColors.getColor(context, R.attr.colorPrimaryContainer, surface);
        boolean light = androidx.core.graphics.ColorUtils.calculateLuminance(surface) > 0.5;
        return androidx.core.graphics.ColorUtils.blendARGB(surface, tint, light ? 0.85f : 0.55f);
    }
""",
    ),
)
edit(
    "chrome/browser/ui/android/theme/java/src/org/chromium/chrome/browser/ui/theme/ChromeSemanticColorUtils.java",
    (
        "        return context.getColor(R.color.home_surface_background_color);\n",
        "        return org.chromium.components.browser_ui.styles.ChromeColors.getDefaultThemeColor(\n"
        "                context, /* isIncognito= */ false);\n",
    ),
)
edit(
    "chrome/browser/ui/android/theme/java/src/org/chromium/chrome/browser/theme/ThemeUtils.java",
    (
        "            return ContextCompat.getColor(context, R.color.toolbar_text_box_bg_color);\n",
        "            // Lighter than the frame, like a pane of glass on it.\n"
        "            return ColorUtils.getColorWithOverlay(\n"
        "                    color, Color.WHITE, ColorUtils.inNightMode(context) ? 0.1f : 0.55f);\n",
    ),
    (
        "            return isIncognito\n"
        "                    ? ContextCompat.getColor(context, R.color.divider_color_light)\n"
        "                    : SemanticColorUtils.getDividerColor(context);\n",
        "            // A line would cut the card off from its frame.\n"
        "            return toolbarColor;\n",
    ),
)
edit(
    "chrome/browser/ui/android/theme/java/src/org/chromium/chrome/browser/theme/TopUiThemeColorProvider.java",
    (
        "        return isThemingAllowed(tab)\n                && themeColor != TabState.UNSPECIFIED_THEME_COLOR\n",
        "        // The frame keeps its colour whatever site is in it.\n"
        "        return tab.isCustomTab()\n                && isThemingAllowed(tab)\n"
        "                && themeColor != TabState.UNSPECIFIED_THEME_COLOR\n",
    ),
)
path = "chrome/browser/ui/android/omnibox/java/src/org/chromium/chrome/browser/omnibox/styles/OmniboxResourceProvider.java"
text = open(path).read()
for name in ("getSuggestionsDropdownBackgroundColor", "getScrolledOmniboxBackgroundColor"):
    start = f"    public @ColorInt int {name}() {{\n"
    assert text.count(start) == 1, name
    text = text.replace(
        start,
        start + "        if (!isIncognito()) return ChromeColors.getDefaultThemeColor(mContext, false);\n",
    )
open(path, "w").write(text)

path = "components/browser_ui/widget/android/java/res/values/dimens.xml"
text, found = re.subn(
    r'(name="modern_toolbar_background_corner_radius">)\d+dp', r"\g<1>14dp", open(path).read())
assert found == 1
open(path, "w").write(text)

# ---- The page as a card ----
# The engine can set a page in from the sides to make room for a panel on tablets. This uses the same.
edit(
    SRC + "compositor/CompositorViewHolder.java",
    (
        "        if (ChromeFeatureList.sSkipDetachedTabResizeOnSizeChanged.isEnabled()) {\n"
        "            view.setContentOffsetXPix(sideUiLeftMargin);\n",
        f"        int frame = {FRAME}.inset(tab, mShowingFullscreen);\n"
        "        sideUiLeftMargin += frame;\n"
        "        horizontalViewportInsets += 2 * frame;\n"
        "        if (tab == getCurrentTab() && mLayoutManager != null) {\n"
        "            mLayoutManager.setContentOffsetX(sideUiLeftMargin);\n"
        "        }\n"
        "        if (ChromeFeatureList.sSkipDetachedTabResizeOnSizeChanged.isEnabled()) {\n"
        "            view.setContentOffsetXPix(sideUiLeftMargin);\n",
    ),
    (
        "    private void adjustRectForSideUi(RectF outRect) {\n",
        "    private void adjustRectForSideUi(RectF outRect) {\n"
        f"        int frame = {FRAME}.inset(getCurrentTab(), mShowingFullscreen);\n"
        "        outRect.left += frame;\n"
        "        outRect.right -= frame;\n",
    ),
    (
        "        @Px int leftSideUiWidth = sideUiSpecs.getReservedWidth(AnchorSide.LEFT);\n"
        "        mLayoutManager",
        "        @Px\n        int leftSideUiWidth =\n"
        "                sideUiSpecs.getReservedWidth(AnchorSide.LEFT)\n"
        f"                        + {FRAME}.inset(getCurrentTab(), mShowingFullscreen);\n"
        "        mLayoutManager",
    ),
    (
        "        mShowingFullscreen = isInFullscreen;\n",
        "        mShowingFullscreen = isInFullscreen;\n"
        "        post(() -> updateWebContentsSize(getCurrentTab()));\n",
    ),
    (
        "        Tab tab = mTabModelSelector.getCurrentTab();\n        setTab(tab);\n",
        "        Tab tab = mTabModelSelector.getCurrentTab();\n        setTab(tab);\n"
        "        updateWebContentsSize(tab);\n",
    ),
)
edit(
    SRC + "compositor/layouts/StaticLayout.java",
    (
        "        mModel.set(LayoutTab.BACKGROUND_COLOR, ThemeUtils.getBackgroundColor(tab));\n",
        "        mModel.set(\n                LayoutTab.BACKGROUND_COLOR,\n"
        f"                {FRAME}.inset(tab, false) > 0\n"
        f"                        ? {FRAME}.colour(mContext, tab.isIncognito())\n"
        "                        : ThemeUtils.getBackgroundColor(tab));\n",
    ),
)
edit(
    "chrome/browser/android/compositor/scene_layer/static_tab_scene_layer.cc",
    (
        "  return root && root->bounds() != layer_->bounds();\n",
        "  return root && (root->bounds() != layer_->bounds() ||\n"
        "                  (content_layer_ && content_layer_->layer()->position().x() > 0));\n",
    ),
    (
        "  content_layer_->layer()->SetPosition(gfx::PointF(x, y));\n",
        """  // A page that's set in from the sides is a card with round corners at the top. It goes on past the
  // bottom of the screen, so there are none there. They're part of the layer, so they move with it.
  scoped_refptr<cc::slim::Layer> root = layer_->RootLayer();
  if (x > 0 && root && !root->bounds().IsEmpty()) {
    const float radius = 3 * x;
    content_layer_->layer()->SetBounds(
        gfx::Size(root->bounds().width() - 2 * static_cast<int>(x), root->bounds().height()));
    content_layer_->layer()->SetRoundedCorner(gfx::RoundedCornersF(radius, radius, 0, 0));
  } else {
    content_layer_->layer()->SetRoundedCorner(gfx::RoundedCornersF());
  }
  content_layer_->layer()->SetPosition(gfx::PointF(x, y));
""",
    ),
    (
        '#include "ui/android/view_android.h"\n',
        '#include "ui/android/view_android.h"\n#include "ui/gfx/geometry/point_f.h"\n'
        '#include "ui/gfx/geometry/rounded_corners_f.h"\n#include "ui/gfx/geometry/size.h"\n',
    ),
)

# ---- The sidebar and glass ----
edit(
    SRC + "ChromeTabbedActivity.java",
    (
        """        boolean isBottomBarEnabledOnGts =
                BottomBarConfigUtils.shouldShowOnGts()
                        && BottomBarConfigUtils.isBottomBarEnabled(this);
        if (isBottomBarEnabledOnGts) {
""",
        """        if (org.chromium.chrome.browser.search_app.SearchSidebar.open(this, this::showOverview)) {
            return;
        }

        boolean isBottomBarEnabledOnGts =
                BottomBarConfigUtils.shouldShowOnGts()
                        && BottomBarConfigUtils.isBottomBarEnabled(this);
        if (isBottomBarEnabledOnGts) {
""",
    ),
)
edit(
    "chrome/browser/ui/android/appmenu/internal/java/src/org/chromium/chrome/browser/ui/appmenu/AppMenu.java",
    (
        """                    popupPosition[0],
                    popupPosition[1]);
        } catch (WindowManager.BadTokenException e) {
""",
        """                    popupPosition[0],
                    popupPosition[1]);
            glass(mainPopup);
        } catch (WindowManager.BadTokenException e) {
""",
    ),
    (
        "    private int calculateMenuHeight() {\n",
        """    /** Lets the page shine through the menu, softly. Without blur the menu stays solid. */
    private static void glass(PopupWindow popup) {
        View content = popup.getContentView();
        WindowManager windows = content.getContext().getSystemService(WindowManager.class);
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.S
                || !windows.isCrossWindowBlurEnabled()
                || content.getBackground() == null) {
            return;
        }
        View root = content.getRootView();
        if (!(root.getLayoutParams() instanceof WindowManager.LayoutParams place)) return;
        content.getBackground().mutate().setAlpha(0xD0);
        place.flags |= WindowManager.LayoutParams.FLAG_BLUR_BEHIND;
        place.setBlurBehindRadius(
                Math.round(10 * content.getResources().getDisplayMetrics().density));
        windows.updateViewLayout(root, place);
    }

    private int calculateMenuHeight() {
""",
    ),
)
