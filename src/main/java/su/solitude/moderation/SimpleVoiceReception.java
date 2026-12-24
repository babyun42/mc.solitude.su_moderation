package su.solitude.moderation;

/** Keep Simple Voice Chat's incoming stream open without enabling the microphone or changing its settings. */
public final class SimpleVoiceReception {
    private static volatile boolean requested;
    private static volatile boolean receiveOnly;
    private static volatile Runnable sync;

    static void setRequested(boolean enabled) {
        if (requested == enabled) return;
        requested = enabled;
        Runnable refresh = sync;
        if (refresh != null) refresh.run();
    }

    public static boolean syncDisabled(boolean disabled, boolean connected, boolean available, Runnable refresh) {
        sync = connected ? refresh : null;
        receiveOnly = requested && disabled && connected && available;
        return disabled && !receiveOnly;
    }

    public static boolean receiveOnly() {
        return requested && receiveOnly;
    }

    static void disconnect() {
        requested = false;
        receiveOnly = false;
        sync = null;
    }

    private SimpleVoiceReception() {}
}
