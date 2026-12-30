package org.telegram.messenger.purple;

/**
 * Telegram's News feed, which its server turns on per account (the news_feed app config). Purple leaves it out:
 * the News main tab takes the place where Purple shows Playlists. Without it every screen behaves as it does for
 * an account the server gives no News, and channels stay in the chat list.
 */
public final class PurpleNews {
    public static boolean offered() {
        return false;
    }

    private PurpleNews() {
    }
}
