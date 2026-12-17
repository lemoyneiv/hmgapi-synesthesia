package dev.lemoyne.synesthesia;

import android.os.IBinder;
import android.os.Parcel;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.reflect.Method;

/**
 * Persistent Binder helper started by synesthesiad via /system/bin/app_process.
 * Caches both com.hkmc.micom.system (ambient lamp RGB/config/status) and
 * com.hkmc.micom.hev (EV motor Wh, regen, odometer, climate & trip unit) IBinder
 * handles so lamp and telemetry transactions execute in under 0.3 ms without
 * forking /system/bin/service on every update or 4 Hz energy sample.
 */
public final class LampHelper {
    private static final String LAMP_DESCRIPTOR = "com.hkmc.micom.ISystemService";
    private static final String HEV_DESCRIPTOR = "com.hkmc.hev.IHEVService";
    private static Method getServiceMethod;
    private static String serviceName = "com.hkmc.micom.system";
    private static String hevServiceName = "com.hkmc.micom.hev";
    private static IBinder binder;
    private static IBinder hevBinder;
    private static String hevDescriptor;

    private static IBinder lookupService(String name) throws Exception {
        if (getServiceMethod == null) {
            Class<?> sm = Class.forName("android.os.ServiceManager");
            getServiceMethod = sm.getMethod("getService", String.class);
        }
        return (IBinder) getServiceMethod.invoke(null, name);
    }

    private static IBinder getBinder() throws Exception {
        if (binder != null && binder.isBinderAlive()) return binder;
        binder = lookupService(serviceName);
        return binder;
    }

    private static IBinder getHevBinder() throws Exception {
        if (hevBinder != null && hevBinder.isBinderAlive()) return hevBinder;
        hevBinder = lookupService(hevServiceName);
        if (hevBinder != null) {
            String desc = null;
            try {
                desc = hevBinder.getInterfaceDescriptor();
            } catch (Throwable ignored) {
            }
            hevDescriptor = (desc != null && !desc.isEmpty()) ? desc : HEV_DESCRIPTOR;
        }
        return hevBinder;
    }

    private static void transactRgb(int r, int g, int b) throws Exception {
        IBinder svc = getBinder();
        if (svc == null) return;
        Parcel data = Parcel.obtain(), reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(LAMP_DESCRIPTOR);
            data.writeByteArray(new byte[]{(byte) ((r >> 8) & 0xff), (byte) (r & 0xff)});
            data.writeByteArray(new byte[]{(byte) ((g >> 8) & 0xff), (byte) (g & 0xff)});
            data.writeByteArray(new byte[]{(byte) ((b >> 8) & 0xff), (byte) (b & 0xff)});
            if (!svc.transact(78, data, reply, 0)) binder = null;
            else reply.readException();
        } finally {
            reply.recycle();
            data.recycle();
        }
    }

    private static void transactConfig(int mode, int val) throws Exception {
        IBinder svc = getBinder();
        if (svc == null) return;
        Parcel data = Parcel.obtain(), reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(LAMP_DESCRIPTOR);
            data.writeInt(mode);
            data.writeInt(val);
            if (!svc.transact(77, data, reply, 0)) binder = null;
            else reply.readException();
        } finally {
            reply.recycle();
            data.recycle();
        }
    }

    private static void transactRequestStatus() throws Exception {
        IBinder svc = getBinder();
        if (svc == null) return;
        Parcel data = Parcel.obtain(), reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(LAMP_DESCRIPTOR);
            if (!svc.transact(76, data, reply, 0)) binder = null;
            else reply.readException();
        } finally {
            reply.recycle();
            data.recycle();
        }
    }

    private static Integer transactHev(int flag) {
        try {
            IBinder svc = getHevBinder();
            if (svc == null) return null;
            String desc = (hevDescriptor != null && !hevDescriptor.isEmpty()) ? hevDescriptor : HEV_DESCRIPTOR;
            Parcel data = Parcel.obtain(), reply = Parcel.obtain();
            try {
                data.writeInterfaceToken(desc);
                data.writeInt(flag);
                if (!svc.transact(3, data, reply, 0)) {
                    hevBinder = null;
                    return null;
                }
                reply.readException();
                int v = reply.readInt();
                return v == -1 ? null : Integer.valueOf(v);
            } finally {
                reply.recycle();
                data.recycle();
            }
        } catch (Throwable t) {
            hevBinder = null;
            return null;
        }
    }

    public static void main(String[] args) {
        if (args.length > 0 && args[0] != null && !args[0].isEmpty()) {
            serviceName = args[0];
        }
        if (args.length > 1 && args[1] != null && !args[1].isEmpty()) {
            hevServiceName = args[1];
        }
        try {
            getBinder();
        } catch (Throwable ignored) {
        }
        try {
            getHevBinder();
        } catch (Throwable ignored) {
        }
        System.out.println("ready");
        System.out.flush();

        BufferedReader in = new BufferedReader(new InputStreamReader(System.in));
        String line;
        try {
            while ((line = in.readLine()) != null) {
                String[] p = line.trim().split("\\s+");
                if (p.length == 0 || p[0].isEmpty()) continue;
                if ("hev".equals(p[0])) {
                    StringBuilder sb = new StringBuilder("hev");
                    for (int i = 1; i < p.length; i++) {
                        Integer v = null;
                        try {
                            v = transactHev(Integer.parseInt(p[i]));
                        } catch (NumberFormatException ignored) {
                        }
                        sb.append(' ');
                        if (v != null) sb.append(v.intValue());
                        else sb.append('x');
                    }
                    System.out.println(sb.toString());
                    System.out.flush();
                    continue;
                }
                boolean sync = "sync".equals(p[p.length - 1]);
                try {
                    if ("rgb".equals(p[0]) && p.length >= 4) {
                        transactRgb(Integer.parseInt(p[1]), Integer.parseInt(p[2]), Integer.parseInt(p[3]));
                    } else if ("cfg".equals(p[0]) && p.length >= 3) {
                        transactConfig(Integer.parseInt(p[1]), Integer.parseInt(p[2]));
                    } else if ("req".equals(p[0])) {
                        transactRequestStatus();
                    }
                } catch (Throwable t) {
                    binder = null;
                }
                if (sync) {
                    System.out.println("ok");
                    System.out.flush();
                }
            }
        } catch (Throwable ignored) {
        }
    }
}
