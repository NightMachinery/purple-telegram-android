package org.telegram.messenger;

public class DispatchQueue2 {
    public boolean postRunnable(Runnable task) {
        AndroidUtilities.runOnUIThread(task);
        return true;
    }
}
