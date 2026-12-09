package com.thorguard.app;

import android.os.IBinder;
import android.os.Parcel;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;

/**
 * AYN's PServer firmware service: runs a command with root permissions.
 * It is the same door ClusterTune uses. Consoles from other brands do not have it.
 *
 * The credit for this door goes to Aurelio Bernal, author of ClusterTune, who documented how to
 * talk to the service and published it under the MIT licence.
 *
 * This file is adapted from PServerHostLauncher.kt in ClusterTune 1.5.0
 * (https://github.com/AurelioB/ClusterTune), Copyright (c) 2026 Aurelio Bernal, MIT licence.
 * The command checks, the message layout and its comment come from there, ported from Kotlin to
 * Java. The licence text is in THIRD_PARTY_LICENSES.md and, inside the APK, in assets/licenses.txt.
 */
final class PServer {
    private PServer() {
    }

    /** The service once found. While it stays alive there is no need to look it up again. */
    private static volatile IBinder cached;

    private static IBinder service() {
        IBinder b = cached;
        if (b != null && b.isBinderAlive()) {
            return b;
        }
        b = find();
        cached = b;
        return b;
    }

    private static IBinder find() {
        try {
            Class<?> sm = Class.forName("android.os.ServiceManager");
            Method m = sm.getMethod("checkService", String.class);
            return (IBinder) m.invoke(null, "PServerBinder");
        } catch (Throwable t) {
            return null;
        }
    }

    static boolean available() {
        IBinder b = service();
        return b != null && b.isBinderAlive();
    }

    /** Sends the command without waiting for its output. Returns false if the service does not accept it. */
    static boolean exec(String command) {
        if (command == null || command.isEmpty() || command.indexOf('\0') >= 0) {
            return false;
        }
        // The firmware truncates commands at 255 bytes.
        if (command.getBytes(StandardCharsets.UTF_8).length > 255) {
            return false;
        }
        IBinder b = service();
        if (b == null || !b.isBinderAlive()) {
            return false;
        }
        Parcel request = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            // Layout: an int with the number of strings and then the strings, with no header. The
            // last string says whether the output is wanted; "0" means no.
            request.writeInt(2);
            request.writeString(command);
            request.writeString("0");
            return b.transact(0, request, reply, 0);
        } catch (Throwable t) {
            return false;
        } finally {
            reply.recycle();
            request.recycle();
        }
    }
}
