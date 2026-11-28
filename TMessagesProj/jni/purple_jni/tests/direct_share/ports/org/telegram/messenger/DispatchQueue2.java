package org.telegram.messenger;

import java.util.ArrayList;
import java.util.List;

public final class DispatchQueue2 {
    public final List<Runnable> pending = new ArrayList<>();

    public boolean postRunnable(Runnable task) {
        pending.add(task);
        return true;
    }

    public void drain() {
        while (!pending.isEmpty()) {
            pending.remove(0).run();
        }
    }
}
