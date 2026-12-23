// Search: answers cookie banners. Uses DuckDuckGo's autoconsent (MPL-2.0) and its list of banners.
// consent.js next to this is the bundle. To make it again, unpack the npm package @duckduckgo/autoconsent@19.5.0,
// put this file in search/ there, and run:
//   npx esbuild --bundle --minify --charset=ascii --format=iife --target=es2022 search/content.ts --outfile=consent.js
import AutoConsent from '../lib/web';
import { filterCompactRules, type IndexedCMPRuleset } from '../lib/encoding';
import compactRules from '../rules/compact-rules.json';

declare global {
    interface Window { searchCookies?: string; searchCookiesDone?: boolean; }
}

// Search sets window.searchCookies to "optIn" or "optOut" before this.
if (!window.searchCookiesDone && window.searchCookies) {
    window.searchCookiesDone = true;
    const consent = new AutoConsent(async () => {});
    consent.initialize(
        {
            enabled: true,
            autoAction: window.searchCookies as 'optIn' | 'optOut',
            isMainWorld: true,
            enablePrehide: true,
            enableCosmeticRules: true,
            enableHeuristicDetection: true,
            heuristicMode: 'tier2',
            detectRetries: 20,
            logs: { lifecycle: false, rulesteps: false, detectionsteps: false, evals: false, errors: false, messages: false, waits: false },
        },
        {
            autoconsent: [],
            compact: filterCompactRules(compactRules as unknown as IndexedCMPRuleset, {
                url: window.location.href,
                mainFrame: window.top === window,
            }),
        },
    );

    // The library declines banners it doesn't know, but never accepts them, so this does.
    if (window.searchCookies === 'optIn' && window.top === window) {
        const about = /cookie|gdpr|kakor|informasjonskapsler|evästeet|datenschutz|consent/i;
        const yes =
            /^(accept|allow|agree|i agree|i accept|got it|ok|okay|accept(era)? (all|alla)|(accept|allow)( all)?( cookies)?|yes, i agree|godkänn( alla)?( kakor| cookies)?|acceptera( alla)?( kakor| cookies)?|tillåt( alla)?( kakor| cookies)?|jag (godkänner|accepterar)|godta( alle)?|tillat alle|accepter( alle)?|hyväksy( kaikki)?|alle akzeptieren|akzeptieren|zustimmen|tout accepter|accepter|aceptar( todo| todas)?|accetta( tutti)?|alles accepteren|akkoord)$/i;
        const words = (el: Element) => (el.textContent || '').trim().replace(/\s+/g, ' ');
        const floats = (el: Element | null) => {
            for (let up = el; up && up !== document.body; up = up.parentElement) {
                const position = getComputedStyle(up).position;
                if (position === 'fixed' || position === 'sticky' || up.matches('dialog[open], [role="dialog"], [aria-modal="true"]')) return up;
            }
            return null;
        };
        const answer = () => {
            for (const el of document.querySelectorAll<HTMLElement>('button, [role="button"], a, input[type="button"], input[type="submit"]')) {
                const text = el instanceof HTMLInputElement ? el.value : words(el);
                if (text.length > 40 || !yes.test(text) || !el.getClientRects().length) continue;
                const box = floats(el);
                if (!box || !about.test(words(box)) || words(box).length > 4000 || box.querySelector('input[type="password"], input[type="email"]')) continue;
                el.click();
                return true;
            }
            return false;
        };
        let tries = 0;
        const timer = setInterval(() => {
            if (answer() || ++tries === 8) clearInterval(timer);
        }, 1500);
    }
}
