package org.telegram.messenger.purple;

import org.telegram.messenger.MessageObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;

public final class PurplePinnedSongs {
    private final HashSet<String> seen = new HashSet<>();
    private final ArrayList<MessageObject> songs = new ArrayList<>();

    public void add(long peer, MessageObject song) {
        if (song.getId() > 0 && song.getDialogId() == peer && song.isMusic()
                && seen.add(peer + ":" + song.getId())) songs.add(song);
    }

    public ArrayList<MessageObject> oldestFirst(MessageObject current) {
        ArrayList<MessageObject> result = new ArrayList<>(songs);
        Collections.reverse(result);
        useCurrent(result, current);
        return result;
    }

    private static boolean useCurrent(ArrayList<MessageObject> list, MessageObject current) {
        for (int i = 0; i < list.size(); i++) {
            MessageObject song = list.get(i);
            if (song.getDialogId() == current.getDialogId() && song.getId() == current.getId()) {
                list.set(i, current);
                return true;
            }
        }
        return false;
    }

    public static void restore(ArrayList<MessageObject> original, MessageObject current) {
        if (useCurrent(original, current)) return;
        int position = 0;
        while (position < original.size() && original.get(position).messageOwner.date < current.messageOwner.date)
            position++;
        original.add(position, current);
    }

    public static int entry(int size, boolean next, boolean reversed) {
        return next == reversed ? 0 : size - 1;
    }
}
