    /** The menu for a page: this site first, then tabs, your things, the page, and Mosey itself. */
    private void populateSearchMenu(
            MVCListAdapter.ModelList modelList,
            @Nullable Tab currentTab,
            GURL url,
            boolean isNativePage,
            boolean isFileScheme,
            boolean isContentScheme) {
        boolean isIncognitoForced = IncognitoUtils.isIncognitoModeForced(getProfileFromTabModel());
        boolean isIncognito = isIncognitoShowing();
        boolean icons = shouldShowIconBeforeItem();

        if (org.chromium.chrome.browser.search_app.SearchSite.isFor(currentTab)) {
            modelList.add(
                    buildSearchItem(
                            R.id.search_site_menu_id, "This site", R.drawable.ic_tune_24dp));
            AppMenuItemUtils.maybeAddDividerLine(modelList, R.id.divider_line_id);
        }

        if (!IncognitoUtils.shouldOpenIncognitoAsWindow() || !isIncognito || isIncognitoForced) {
            modelList.add(buildNewTabItem(isIncognitoForced));
        }
        if (!shouldShowNewIncognitoWindow() || isIncognito) {
            modelList.add(buildNewIncognitoTabItem());
        }
        if (mTabGroupItemBuilder.shouldShowTabGroupsParentItem(currentTab)) {
            modelList.add(mTabGroupItemBuilder.buildTabGroupsParentItem(currentTab));
        }
        if (shouldShowNewWindow()) modelList.add(buildNewWindowItem(isIncognitoForced));
        if (shouldShowNewIncognitoWindow()) modelList.add(buildNewIncognitoWindowItem());
        if (shouldShowMoveToOtherWindow()) modelList.add(buildMoveToOtherWindowItem());
        if (MultiWindowUtils.shouldShowManageWindowsMenu()) modelList.add(buildManageWindowsItem());
        if (currentTab != null && HomepageManager.getInstance().shouldShowHomepageMenuItem()) {
            modelList.add(buildHomepageItem());
        }
        AppMenuItemUtils.maybeAddDividerLine(modelList, R.id.divider_line_id);

        if (mHistoryItemBuilder.shouldShowHistoryParentItem()) {
            modelList.add(mHistoryItemBuilder.buildHistoryParentItem());
        }
        modelList.add(mBookmarksItemBuilder.buildBookmarksParentItem(currentTab));
        modelList.add(buildDownloadsItem());
        if (shouldShowExtensionsItem()) modelList.add(buildExtensionsParentItem());
        if (shouldShowPasswordsAndAutofillParentItem()) {
            modelList.add(buildPasswordsAndAutofillParentItem());
        }
        AppMenuItemUtils.maybeAddDividerLine(modelList, R.id.divider_line_id);

        if (shouldShowSaveAndShareItem(
                currentTab, isNativePage, isFileScheme, isContentScheme, url)) {
            modelList.add(
                    buildSaveAndShareItem(
                            currentTab, isNativePage, isFileScheme, isContentScheme, url));
        }
        if (shouldShowFindInPageItem(currentTab)) modelList.add(buildFindInPageItem(currentTab));
        if (shouldShowTranslateMenuItem(currentTab)) {
            modelList.add(buildTranslateMenuItem(currentTab, icons));
        }
        ListItem desktop = maybeBuildRequestDesktopSiteListItem(currentTab, isNativePage, icons);
        if (desktop != null) modelList.add(desktop);
        if (shouldShowPageZoomItem(currentTab) && !isReaderModeShowing(currentTab)) {
            modelList.add(buildPageZoomItem(currentTab));
        }
        if (shouldShowPrintItem(currentTab)) modelList.add(buildPrintItem(currentTab));
        if (shouldShowOpenWithItem(currentTab)) {
            modelList.add(buildOpenWithItem(currentTab, icons));
        }
        if (shouldShowOpenInAppItem()) modelList.add(buildOpenInAppItem());
        if (shouldShowAutoDarkItem(currentTab, isNativePage)) {
            modelList.add(buildAutoDarkItem(currentTab, isNativePage, icons));
        }
        if (shouldShowGetImageDescriptionsItem(currentTab)) {
            modelList.add(buildGetImageDescriptionsItem(currentTab));
        }
        if (mMoreToolsItemBuilder.shouldShowMoreToolsItem(currentTab)) {
            modelList.add(buildMoreToolsItem(currentTab));
        }
        AppMenuItemUtils.maybeAddDividerLine(modelList, R.id.divider_line_id);

        if (shouldShowQuickDeleteItem()) modelList.add(buildQuickDeleteItem());
        modelList.add(buildSettingsItem());
        if (shouldShowManagedByMenuItem(currentTab)) {
            AppMenuItemUtils.maybeAddDividerLine(modelList, R.id.managed_by_divider_line_id);
            modelList.add(buildManagedByItem(currentTab));
        }
    }

