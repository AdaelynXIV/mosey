// Adds an Add to Search button to add-on pages on addons.mozilla.org.
// The bar sits outside the part of the page Mozilla's own code looks after, so the two don't get in each other's way.
(() => {
  if (window.searchAddons) return;
  window.searchAddons = true;

  const sheet = new CSSStyleSheet();
  sheet.replaceSync(`
    .GetFirefoxButton, .GetFirefoxBanner, .GetFirefoxButton-callout { display: none !important; }
    #search-addon { all: initial; position: fixed; z-index: 2147483647; left: 12px; right: 12px; bottom: 12px; padding: 12px;
      display: flex; flex-direction: column; gap: 8px; border-radius: 20px; background: #262626; color: #ededed;
      font: 14px/1.4 system-ui, sans-serif; box-shadow: 0 4px 24px #0006; }
    #search-addon a { all: unset; cursor: pointer; text-align: center; padding: 12px; border-radius: 12px; }
    #search-addon a.add { background: #ededed; color: #171717; font-weight: 600; }
    #search-addon span { text-align: center; }
    #search-addon span:empty { display: none; }
  `);
  document.adoptedStyleSheets = [...document.adoptedStyleSheets, sheet];

  let shown = '';
  let bar = null;

  let busy = 0;

  const say = (text, button) => {
    if (!bar) return;
    bar.querySelector('span').textContent = text;
    bar.querySelector('.add').textContent = button;
  };

  const settle = (text, added) => {
    clearTimeout(busy);
    busy = 0;
    say(text, added ? 'Added' : 'Add to Search');
  };

  const show = (addon) => {
    const name = typeof addon.name === 'string' ? addon.name : Object.values(addon.name || {}).find(Boolean) || addon.slug;
    bar = document.createElement('div');
    bar.id = 'search-addon';
    const add = document.createElement('a');
    add.className = 'add';
    // The id after the # tells Search which one it is.
    add.href = addon.current_version.file.url + '#' + encodeURIComponent(addon.guid);
    add.addEventListener('click', (e) => {
      if (busy) return e.preventDefault();
      busy = setTimeout(() => settle('That took too long. Try again.', false), 120000);
      say('', 'Adding…');
    });
    const other = document.createElement('a');
    other.textContent = 'Look for a Chrome version first';
    other.href = 'https://chromewebstore.google.com/search/' + encodeURIComponent(name);
    bar.append(add, document.createElement('span'), other);
    say('Made for Firefox, so parts of it may not work.', 'Add to Search');
    document.documentElement.append(bar);
  };

  const look = async () => {
    const slug = (location.pathname.match(/\/addon\/([^/]+)/) || [])[1] || '';
    if (slug === shown) return;
    shown = slug;
    if (bar) bar.remove();
    bar = null;
    clearTimeout(busy);
    busy = 0;
    if (!slug) return;
    try {
      const answer = await fetch(`/api/v5/addons/addon/${slug}/?lang=en-US`);
      const addon = await answer.json();
      const file = addon.current_version && addon.current_version.file;
      const ours = file && new URL(file.url).origin === 'https://addons.mozilla.org';
      if (slug === shown && addon.type === 'extension' && ours) show(addon);
    } catch (e) {
      // Without an answer there's nothing to add, so the page stays as it is.
    }
  };

  addEventListener('search-addon', (e) => settle(e.detail.text, e.detail.added));
  new MutationObserver(look).observe(document.documentElement, {childList: true, subtree: true});
  addEventListener('popstate', look);
  look();
})();
