package org.chromium.chrome.browser.search_app;

import android.content.Context;

import org.chromium.base.ContextUtils;
import org.chromium.base.Token;
import org.chromium.chrome.browser.tab.Tab;
import org.chromium.chrome.browser.tabmodel.TabGroupMergeNotificationType;
import org.chromium.chrome.browser.tabmodel.TabModel;
import org.chromium.ui.widget.Toast;
import org.chromium.url.GURL;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Sorts loose tabs into groups by what kind of site they are. It goes by a list of sites that comes with
 * Search, so nothing about your tabs leaves the phone. Groups you made yourself are left alone.
 */
public class SearchTabs {
    private static class Kind {
        final String mName;
        // The numbers in components/tab_groups/tab_group_color.h.
        final int mColour;
        final String[] mSites;

        Kind(String name, int colour, String sites) {
            mName = name;
            mColour = colour;
            mSites = sites.trim().split("\\s+");
        }
    }

    // A site with a / in it only counts for addresses that start that way. The first that fits wins.
    private static final Kind[] KINDS = {
        new Kind(
                "NSFW",
                0,
                "pornhub.com xvideos.com xnxx.com xhamster.com redtube.com youporn.com spankbang.com"
                        + " onlyfans.com fansly.com chaturbate.com stripchat.com bongacams.com"
                        + " cam4.com livejasmin.com brazzers.com eporner.com tube8.com beeg.com"
                        + " hqporner.com redgifs.com motherless.com rule34.xxx e621.net"
                        + " gelbooru.com danbooru.donmai.us nhentai.net hanime.tv e-hentai.org"
                        + " literotica.com fapello.com erome.com coomer.su kemono.su f95zone.to"),
        new Kind(
                "Social media",
                1,
                "facebook.com instagram.com x.com twitter.com reddit.com tiktok.com threads.net"
                        + " threads.com bsky.app mastodon.social linkedin.com pinterest.com"
                        + " tumblr.com snapchat.com discord.com flashback.org vk.com quora.com"
                        + " 9gag.com imgur.com"),
        new Kind(
                "Messages",
                7,
                "web.whatsapp.com web.telegram.org messenger.com mail.google.com outlook.com"
                        + " outlook.live.com outlook.office.com mail.yahoo.com proton.me"
                        + " mail.proton.me slack.com teams.microsoft.com messages.google.com"),
        new Kind(
                "Video and music",
                2,
                "youtube.com youtu.be twitch.tv netflix.com disneyplus.com hbomax.com max.com"
                        + " primevideo.com vimeo.com dailymotion.com spotify.com soundcloud.com"
                        + " music.apple.com tidal.com deezer.com crunchyroll.com svtplay.se"
                        + " tv4play.se tv4.se sverigesradio.se viaplay.com viaplay.se kick.com"
                        + " letterboxd.com imdb.com"),
        new Kind(
                "Shopping",
                8,
                "amazon.com amazon.se amazon.de amazon.co.uk ebay.com etsy.com aliexpress.com"
                        + " temu.com shein.com zalando.se zalando.com ikea.com blocket.se tradera.com"
                        + " vinted.se vinted.com prisjakt.nu pricerunner.se pricerunner.com"
                        + " elgiganten.se webhallen.com inet.se komplett.se netonnet.se cdon.se"
                        + " clasohlson.com hm.com walmart.com bestbuy.com target.com apotea.se"
                        + " store.google.com swappie.com"),
        new Kind(
                "News",
                3,
                "aftonbladet.se expressen.se dn.se svd.se svt.se gp.se sydsvenskan.se di.se"
                        + " omni.se bbc.com bbc.co.uk cnn.com nytimes.com theguardian.com reuters.com"
                        + " apnews.com washingtonpost.com theverge.com arstechnica.com wired.com"
                        + " news.google.com news.ycombinator.com bloomberg.com ft.com sweclockers.com"
                        + " nrk.no vg.no dr.dk yle.fi hs.fi spiegel.de lemonde.fr aljazeera.com"
                        + " androidauthority.com 9to5google.com engadget.com techcrunch.com"),
        new Kind(
                "Games",
                6,
                "steampowered.com steamcommunity.com steamdb.info epicgames.com gog.com itch.io"
                        + " roblox.com minecraft.net nexusmods.com ign.com gamespot.com pcgamer.com"
                        + " playstation.com xbox.com nintendo.com ea.com chess.com lichess.org"
                        + " curseforge.com modrinth.com fandom.com speedrun.com op.gg"),
        new Kind(
                "Code and tech",
                4,
                "github.com gitlab.com stackoverflow.com stackexchange.com developer.mozilla.org"
                        + " npmjs.com pypi.org developer.android.com xdaforums.com codepen.io"
                        + " replit.com huggingface.co kaggle.com vercel.com cloudflare.com"
                        + " addons.mozilla.org chromewebstore.google.com chromium.org"),
        new Kind(
                "AI",
                6,
                "chatgpt.com claude.ai gemini.google.com perplexity.ai copilot.microsoft.com"
                        + " grok.com poe.com midjourney.com suno.com deepseek.com"),
        new Kind(
                "Travel",
                7,
                "booking.com airbnb.com airbnb.se hotels.com expedia.com tripadvisor.com"
                        + " skyscanner.net skyscanner.se sj.se sl.se vy.se flysas.com norwegian.com"
                        + " ryanair.com momondo.se google.com/maps google.com/travel"
                        + " maps.google.com openstreetmap.org"),
        new Kind(
                "Money",
                5,
                "swedbank.se seb.se nordea.se handelsbanken.se avanza.se nordnet.se lansforsakringar.se"
                        + " paypal.com klarna.com revolut.com wise.com skatteverket.se"
                        + " tradingview.com coinmarketcap.com coinbase.com binance.com"),
        new Kind(
                "Learning",
                4,
                "wikipedia.org wiktionary.org khanacademy.org coursera.org duolingo.com udemy.com"
                        + " britannica.com arxiv.org scholar.google.com 1177.se quizlet.com"),
    };

    static boolean isAutomatic() {
        return ContextUtils.getApplicationContext()
                .getSharedPreferences("search_look", 0)
                .getBoolean("sort_tabs", false);
    }

    static void setAutomatic(boolean on) {
        ContextUtils.getApplicationContext()
                .getSharedPreferences("search_look", 0)
                .edit()
                .putBoolean("sort_tabs", on)
                .apply();
    }

    /** Sorts when Search starts, if that's turned on. */
    public static void sortOnStart(TabModel tabs) {
        if (isAutomatic() && !tabs.isIncognito()) sort(tabs);
    }

    /** Sorts now, and says what came of it. */
    public static void sortNow(Context context, TabModel tabs) {
        int moved = sort(tabs);
        String text =
                moved == 0
                        ? "There was nothing to sort. A group needs at least two tabs of a kind."
                        : moved == 1 ? "Sorted 1 tab" : "Sorted " + moved + " tabs";
        Toast.makeText(context, text, Toast.LENGTH_LONG).show();
    }

    private static int sort(TabModel tabs) {
        List<List<Tab>> found = new ArrayList<>();
        for (Kind kind : KINDS) found.add(new ArrayList<>());
        for (int i = 0; i < tabs.getCount(); i++) {
            Tab tab = tabs.getTabAt(i);
            if (tab == null || tab.getIsPinned() || tab.getTabGroupId() != null || tab.isClosing()) {
                continue;
            }
            int kind = kindOf(tab.getUrl());
            if (kind >= 0) found.get(kind).add(tab);
        }

        int moved = 0;
        for (int i = 0; i < KINDS.length; i++) {
            List<Tab> loose = found.get(i);
            if (loose.isEmpty()) continue;
            Token group = groupNamed(tabs, KINDS[i].mName);
            if (group != null) {
                tabs.mergeListOfTabsToExistingGroup(
                        loose, group, /* indexInGroup= */ null,
                        TabGroupMergeNotificationType.DONT_NOTIFY);
            } else {
                if (loose.size() < 2) continue;
                Tab first = loose.get(0);
                tabs.mergeListOfTabsToGroup(
                        loose, first, TabGroupMergeNotificationType.DONT_NOTIFY);
                group = first.getTabGroupId();
                if (group == null) continue;
                tabs.setTabGroupTitle(group, KINDS[i].mName);
                tabs.setTabGroupColor(group, KINDS[i].mColour);
            }
            moved += loose.size();
        }
        return moved;
    }

    private static Token groupNamed(TabModel tabs, String name) {
        for (Token group : tabs.getAllTabGroupIds()) {
            if (name.equals(tabs.getTabGroupTitle(group))) return group;
        }
        return null;
    }

    private static int kindOf(GURL url) {
        if (!url.getScheme().equals("https") && !url.getScheme().equals("http")) return -1;
        return kindOf(url.getHost(), url.getPath());
    }

    static int kindOf(String address, String path) {
        String host = address.toLowerCase(Locale.ROOT);
        // Addresses like these say what they are.
        if (host.matches(".*(porn|hentai|xxx|nsfw).*|.*\\.(adult|sex)")) return 0;
        for (int i = 0; i < KINDS.length; i++) {
            for (String site : KINDS[i].mSites) {
                int slash = site.indexOf('/');
                String wanted = slash < 0 ? site : site.substring(0, slash);
                if (!host.equals(wanted) && !host.endsWith("." + wanted)) continue;
                if (slash < 0 || path.startsWith(site.substring(slash))) return i;
            }
        }
        return -1;
    }
}
