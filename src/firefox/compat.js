// Runs before a Firefox add-on's background scripts, and fills in a few names that Firefox has.
(() => {
  if (!globalThis.window) globalThis.window = globalThis;
  const add = (to, name, value) => {
    try {
      if (to && !to[name] && value) to[name] = value;
    } catch (e) {
      // It stays missing, which a careful add-on copes with.
    }
  };
  for (const api of [globalThis.browser, globalThis.chrome]) {
    if (!api) continue;
    add(api, 'menus', api.contextMenus);
    add(api.runtime, 'getBrowserInfo', async () => ({name: 'Search', vendor: '', version: '159.0', buildID: ''}));
  }
})();
