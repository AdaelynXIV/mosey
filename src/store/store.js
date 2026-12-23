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
    [data-search-fit~="hide"] { display: none !important; }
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

  // Google asks people in other browsers to switch to Chrome, in banners and in pop-ups.
  const ask = new RegExp([
    'switch(ing)? to (google )?chrome', '(install|download|get|try|use|using) (google )?chrome\\b', 'google recommends',
    '(byt|byta|växla) till (google )?chrome', '(installera|ladda ner|hämta|använd|använda) (google )?chrome\\b', 'google rekommenderar',
  ].join('|'), 'i');
  const adds = /^(add to|remove from|lägg till i|ta bort från) /i;
  const leaves = /^(no,? thanks|not now|dismiss|close|cancel|maybe later|nej,? tack|inte nu|stäng|avbryt|kanske senare)$/i;
  const words = (el) => (el.textContent || '').trim().replace(/\s+/g, ' ');
  const buttons = 'a[href], button, [role="button"]';

  const hush = () => {
    for (const el of document.body.querySelectorAll(buttons)) {
      const text = words(el) || el.getAttribute('aria-label') || '';
      if (text.length > 60 || adds.test(text) || !ask.test(text)) continue;
      // Extensions can have names like this too, and the page's footer may link to Chrome.
      if (el.closest('footer, [data-search-fit~="hide"]') || (el.getAttribute('href') || '').includes('/detail/')) continue;

      const popup = el.closest('dialog, [role="dialog"], [role="alertdialog"], [aria-modal="true"]');
      if (popup) {
        const all = [...popup.querySelectorAll(buttons)];
        const leave = all.find((b) => leaves.test(words(b)) || leaves.test(b.getAttribute('aria-label') || ''));
        // Closing it the page's own way also takes away the shade behind it.
        if (leave && !popup.dataset.searchClosed) {
          popup.dataset.searchClosed = '1';
          leave.click();
        } else {
          mark(popup, 'hide');
        }
        continue;
      }

      // Take the whole banner, but stop before anything the page needs.
      let box = el;
      for (let up = el.parentElement; up && up !== document.body; up = up.parentElement) {
        if (words(up).length > 320 || up.querySelector('h1, input, nav, main, footer, a[href*="/detail/"]')) break;
        if ([...up.querySelectorAll(buttons)].some((b) => adds.test(words(b)))) break;
        box = up;
      }
      mark(box, 'hide');
    }
  };

  const fit = () => {
    if (document.body) hush();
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
