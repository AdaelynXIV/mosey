// Makes the Chrome Web Store fit a phone. It has to think it's on a computer, or it hides its Add button.
// Goes by what is too wide, not by the page's class names, because those change all the time.
(() => {
  if (window.searchStoreFits) return;
  window.searchStoreFits = true;

  let meta = document.querySelector('meta[name="viewport"]');
  if (!meta) {
    meta = document.createElement('meta');
    meta.name = 'viewport';
    document.head.append(meta);
  }
  // You can still pinch out, in case something doesn't fit.
  meta.content = 'width=device-width, initial-scale=1, minimum-scale=0.25';

  const sheet = new CSSStyleSheet();
  sheet.replaceSync(`
    [data-search-fit~="narrow"] { min-width: 0 !important; max-width: 100% !important; box-sizing: border-box !important; }
    [data-search-fit~="wrap"] { flex-wrap: wrap !important; }
    [data-search-fit~="stack"] { grid-template-columns: minmax(0, 1fr) !important; }
  `);
  document.adoptedStyleSheets = [...document.adoptedStyleSheets, sheet];

  const mark = (el, word) => {
    const had = (el.dataset.searchFit || '').split(' ').filter(Boolean);
    if (had.includes(word)) return false;
    el.dataset.searchFit = [...had, word].join(' ');
    return true;
  };

  // A row you can swipe is meant to be wider than the screen.
  const inRow = (el, width) => {
    for (let p = el.parentElement; p && p !== document.body; p = p.parentElement) {
      if (getComputedStyle(p).overflowX !== 'visible' && p.getBoundingClientRect().right <= width + 1) return true;
    }
    return false;
  };

  const pass = () => {
    const width = document.documentElement.clientWidth;
    let changed = false;
    for (const el of document.body.querySelectorAll('*')) {
      const box = el.getBoundingClientRect();
      if (!box.width || !box.height || box.right <= width + 1 || el.closest('svg') && el.tagName !== 'svg') continue;
      if (inRow(el, width)) continue;
      const parent = el.parentElement;
      const style = getComputedStyle(parent);
      if (style.display.endsWith('flex') && style.flexDirection.startsWith('row')) changed = mark(parent, 'wrap') || changed;
      if (style.display.endsWith('grid')) changed = mark(parent, 'stack') || changed;
      if (box.width > width + 1) changed = mark(el, 'narrow') || changed;
      // Fixing the outer one often fixes what's inside it, so measure again before going deeper.
      if (changed) return true;
    }
    return changed;
  };

  const fit = () => {
    if (!document.body || document.documentElement.clientWidth > 700) return;
    for (let i = 0; i < 60 && pass(); i++);
  };

  let waiting = 0;
  const soon = () => {
    clearTimeout(waiting);
    waiting = setTimeout(fit, 200);
  };
  new MutationObserver(soon).observe(document.documentElement, {childList: true, subtree: true});
  addEventListener('resize', soon);
  addEventListener('load', soon);
  fit();
})();
