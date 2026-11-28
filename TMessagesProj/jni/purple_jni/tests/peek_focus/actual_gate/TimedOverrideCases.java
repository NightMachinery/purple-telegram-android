package org.telegram.messenger.purple;

import org.json.JSONObject;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;

import java.io.File;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;

public final class TimedOverrideCases {
    private static final long PRIVATE_USER = 9_000_000_001L;
    private static final String ACCOUNT = "0-11";
    private static final byte[] SETTINGS = bytes(
            "schema_version=1\n[presets.work]\nlist_order=[]\nhide_everywhere_p=true\n");
    private static final byte[] LOCAL = bytes("[account_work_mode]\n\"0-11\"=\"own\"\n");
    private static final String PEEK = "[[account_peeks]]\naccount=\"0-11\"\nactive=false\n"
            + "deadline_unix=0\nended_by=\"manual\"\n";
    private static final String WORK = "active_preset=\"work\"\n";
    private static int checks;

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private static void check(boolean good, String message) {
        ++checks;
        if (!good) {
            throw new AssertionError(message);
        }
    }

    private static Field field(Class<?> owner, String name) throws Exception {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static PurpleCore.Loaded load(byte[] state) throws Exception {
        PurpleState.data = state;
        PurpleCore.Loaded loaded = PurpleCore.load(SETTINGS, state, "fixture", "android", "mobile");
        check(loaded != null && loaded.ok && !loaded.normal, "real JNI kept Work Mode on");
        field(PurpleGate.class, "loaded").set(null, loaded);
        field(PurpleGate.class, "filtering").set(null, true);
        field(PurpleGate.class, "everLoaded").set(null, true);
        return loaded;
    }

    private static long publishAccount() throws Exception {
        JSONObject made = new JSONObject(PurpleWorkModeModel.createNative(
                LOCAL, ACCOUNT, ACCOUNT, SETTINGS, "fixture/global", null,
                SETTINGS, "fixture/own", null));
        long handle = Long.parseLong(made.getString("handle"));
        PurpleWorkMode.View[] views = new PurpleWorkMode.View[UserConfig.MAX_ACCOUNT_COUNT];
        views[0] = new PurpleWorkMode.View(PurpleAccountFiles.ids[0], made.getInt("mode"), handle,
                PurpleCore.Clock.fromJson(made.getJSONObject("peekClock")));
        Object publication = field(PurpleWorkMode.class, "publication").get(null);
        Class<?> generation = Class.forName("org.telegram.messenger.purple.PurpleWorkMode$Generation");
        Constructor<?> constructor = generation.getDeclaredConstructors()[0];
        constructor.setAccessible(true);
        field(publication.getClass(), "current").set(publication, constructor.newInstance(views, 0L));
        return handle;
    }

    private static byte[] set(byte[] state, int kind, int seconds) {
        String written = PurpleCore.setOverride(state, PRIVATE_USER, kind, seconds);
        check(written != null, "the Android JNI timed override writer accepted the change");
        return bytes(written);
    }

    private static void expect(TLRPC.Dialog dialog, boolean shown, boolean silenced) {
        check(PurpleGate.shown(0, dialog) == shown, "private user visibility");
        ArrayList<TLRPC.Dialog> source = new ArrayList<>(Collections.singletonList(dialog));
        check(PurpleFolders.filterMain(0, 0, source).contains(dialog) == shown,
                "the main-list filter agrees with the private user gate");
        check(PurpleFolders.filterMain(0, 1, source) == source,
                "the main-list gate does not move an archived chat");
        check(PurpleGate.hiddenEverywhere(0, dialog.id) == !shown,
                "the hide-everywhere search and folder decision agrees with the gate");
        check(PurpleNotify.silenced(0, dialog.id) == silenced, "the actual notification gate");
    }

    public static void main(String[] args) throws Exception {
        File production = new File(args[0]).getCanonicalFile();
        for (Class<?> type : new Class<?>[] {PurpleCore.class, PurpleGate.class, PurpleNotify.class}) {
            check(production.equals(new File(type.getProtectionDomain().getCodeSource()
                    .getLocation().toURI()).getCanonicalFile()), "real AGP class " + type.getSimpleName());
        }
        ApplicationLoader.applicationContext = new android.app.Application();
        UserConfig.selectedAccount = 0;
        PurpleAccountFiles.ids[0] = new PurpleAccountFiles.Identity(0, ACCOUNT, 0);

        byte[] state = bytes(WORK + PEEK);
        load(state);
        long handle = publishAccount();
        try {
            TLRPC.TL_user user = new TLRPC.TL_user();
            user.id = PRIVATE_USER;
            user.bot = false;
            MessagesController controller = MessagesController.getInstance(0);
            controller.setHostUser(user);
            TLRPC.TL_dialog dialog = new TLRPC.TL_dialog();
            dialog.id = PRIVATE_USER;
            controller.dialogs_dict.put(dialog.id, dialog);
            check(PurpleGate.kindOf(0, dialog.id) == PurpleCore.KIND_PRIVATE, "non-bot private user");
            expect(dialog, false, true);

            for (int seconds : new int[] {1800, 86400}) {
                state = set(state, PurpleCore.OVERRIDE_SHOW, seconds);
                PurpleCore.Loaded reloaded = load(state);
                check(reloaded.clock.overrides.size() == 1, "saved Peek must not swallow Show until");
                PurpleCore.Override override = reloaded.clock.overrides.get(0);
                check(override.peer == PRIVATE_USER && override.until - override.from == seconds,
                        "the peer and selected duration survived state reload");
                expect(dialog, true, false);
            }

            state = set(state, PurpleCore.OVERRIDE_NOTIFY, 1800);
            load(state);
            expect(dialog, false, false);

            state = set(state, PurpleCore.OVERRIDE_HIDE, 1800);
            load(state);
            expect(dialog, false, true);

            state = set(state, PurpleCore.OVERRIDE_SHOW, 0);
            load(state);
            expect(dialog, false, true);

            load(bytes(WORK + "overrides=[{peer=" + PRIVATE_USER
                    + ",kind=\"show\",started=1,until=2,preset=\"work\"}]\n" + PEEK));
            expect(dialog, false, true);
        } finally {
            PurpleWorkModeModel.retireNative(new long[] {handle});
        }
        System.out.println("TIMED_OVERRIDE_CHECKS=" + checks);
    }
}
