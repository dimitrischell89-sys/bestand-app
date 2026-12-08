package de.bestand.profile;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Set;
import java.util.UUID;

/**
 * Minimal driver for Brother P-touch tape printers (PT-P710BT and similar)
 * using the PT raster command set over Bluetooth Classic (SPP).
 */
public class PTouch {
    private static final UUID SPP = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");

    /** Tape width (mm) -> {print pins, left margin pins} on a 128-pin head. */
    public static int[] pins(int mm) {
        switch (mm) {
            case 4: return new int[]{24, 52};
            case 6: return new int[]{32, 48};
            case 9: return new int[]{50, 39};
            case 12: return new int[]{70, 29};
            case 18: return new int[]{112, 8};
            default: return new int[]{128, 0};
        }
    }

    @SuppressLint("MissingPermission")
    public static BluetoothDevice findPrinter() throws Exception {
        BluetoothAdapter ad = BluetoothAdapter.getDefaultAdapter();
        if (ad == null) throw new Exception("Bluetooth not available");
        if (!ad.isEnabled()) throw new Exception("BT_OFF");
        Set<BluetoothDevice> bonded = ad.getBondedDevices();
        for (BluetoothDevice d : bonded) {
            String n = d.getName();
            if (n != null && (n.startsWith("PT-") || n.toUpperCase().contains("P710") || n.toUpperCase().contains("P-TOUCH"))) return d;
        }
        throw new Exception("NOT_PAIRED");
    }

    @SuppressLint("MissingPermission")
    private static BluetoothSocket connect(BluetoothDevice d) throws Exception {
        try {
            BluetoothAdapter ad = BluetoothAdapter.getDefaultAdapter();
            if (ad != null && ad.isDiscovering()) ad.cancelDiscovery();
        } catch (Throwable ignored) {
            // needs BLUETOOTH_SCAN on Android 12+; not required for connecting
        }
        Exception last = null;
        // 1) standard secure SPP
        try {
            BluetoothSocket s = d.createRfcommSocketToServiceRecord(SPP);
            s.connect();
            return s;
        } catch (Exception e) {
            last = e;
        }
        // 2) insecure SPP
        try {
            BluetoothSocket s = d.createInsecureRfcommSocketToServiceRecord(SPP);
            s.connect();
            return s;
        } catch (Exception e) {
            last = e;
        }
        // 3) fixed RFCOMM channel 1 (works on many Brother printers when SDP lookup fails)
        try {
            java.lang.reflect.Method m = d.getClass().getMethod("createRfcommSocket", int.class);
            BluetoothSocket s = (BluetoothSocket) m.invoke(d, 1);
            s.connect();
            return s;
        } catch (Exception e) {
            if (last == null) last = e;
        }
        throw new Exception("CONNECT_FAILED: " + (last == null ? "" : last.getMessage()));
    }

    private static byte[] readStatus(InputStream in, long timeoutMs) throws Exception {
        byte[] st = new byte[32];
        int got = 0;
        long end = System.currentTimeMillis() + timeoutMs;
        while (got < 32 && System.currentTimeMillis() < end) {
            if (in.available() > 0) {
                int n = in.read(st, got, 32 - got);
                if (n < 0) break;
                got += n;
            } else {
                Thread.sleep(30);
            }
        }
        return got == 32 ? st : null;
    }

    private static void requestStatus(OutputStream out) throws Exception {
        out.write(new byte[100]);                    // invalidate
        out.write(new byte[]{0x1B, 0x40});           // initialize
        out.write(new byte[]{0x1B, 0x69, 0x53});     // status request
        out.flush();
    }

    private static String errorText(byte[] st) {
        int e1 = st[8] & 0xFF, e2 = st[9] & 0xFF;
        if (e1 == 0 && e2 == 0) return null;
        if ((e1 & 0x01) != 0) return "NO_TAPE";
        if ((e2 & 0x10) != 0) return "COVER_OPEN";
        if ((e1 & 0x04) != 0) return "CUTTER_JAM";
        if ((e1 & 0x08) != 0) return "WEAK_BATTERY";
        if ((e2 & 0x01) != 0) return "WRONG_TAPE";
        if ((e2 & 0x40) != 0) return "OVERHEAT";
        return "ERROR_" + e1 + "_" + e2;
    }

    /** Connects, reads the status and returns {ok, name, widthMm, pins, margin} or {ok:false, error}. */
    public static JSONObject status() throws Exception {
        JSONObject r = new JSONObject();
        BluetoothDevice d = findPrinter();
        try (BluetoothSocket s = connect(d)) {
            OutputStream out = s.getOutputStream();
            InputStream in = s.getInputStream();
            requestStatus(out);
            byte[] st = readStatus(in, 4000);
            int mm = 24;
            if (st != null) {
                String err = errorText(st);
                if (err != null) throw new Exception(err);
                if ((st[10] & 0xFF) > 0) mm = st[10] & 0xFF;
            }
            int[] p = pins(mm);
            r.put("ok", true);
            r.put("name", String.valueOf(d.getName()));
            r.put("widthMm", mm);
            r.put("pins", p[0]);
            r.put("margin", p[1]);
            r.put("statusRead", st != null);
        }
        return r;
    }

    public interface Progress {
        void page(int done);
    }

    /**
     * Prints several labels in ONE job (pages separated by 0x0C), so the tape is not fed
     * and cut extra between labels. Returns the number of pages reported as printed.
     */
    public static int printMulti(java.util.List<byte[]> pages, int widthMm, Progress cb) throws Exception {
        if (pages.isEmpty()) throw new Exception("EMPTY");
        BluetoothDevice d = findPrinter();
        int done = 0;
        try (BluetoothSocket s = connect(d)) {
            OutputStream out = s.getOutputStream();
            InputStream in = s.getInputStream();
            requestStatus(out);
            byte[] st = readStatus(in, 4000);
            if (st != null) {
                String err = errorText(st);
                if (err != null) throw new Exception(err);
            }
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            b.write(new byte[]{0x1B, 0x69, 0x61, 0x01});                     // raster mode
            for (int p = 0; p < pages.size(); p++) {
                byte[] lines = pages.get(p);
                int n = lines.length / 16;
                b.write(new byte[]{0x1B, 0x69, 0x7A, (byte) 0x84, 0x00, (byte) widthMm, 0x00,
                        (byte) (n & 0xFF), (byte) ((n >> 8) & 0xFF), (byte) ((n >> 16) & 0xFF), (byte) ((n >> 24) & 0xFF),
                        (byte) (p == 0 ? 0 : 1), 0x00});                       // print information (page 0 = first)
                b.write(new byte[]{0x1B, 0x69, 0x4D, 0x40});                 // auto cut
                b.write(new byte[]{0x1B, 0x69, 0x4B, 0x08});                 // no chain printing
                b.write(new byte[]{0x1B, 0x69, 0x64, 0x0E, 0x00});           // margin 2 mm
                b.write(new byte[]{0x4D, 0x02});                             // TIFF compression
                for (int i = 0; i < n; i++) {
                    boolean empty = true;
                    for (int k = 0; k < 16; k++) if (lines[i * 16 + k] != 0) { empty = false; break; }
                    if (empty) b.write(0x5A);
                    else {
                        b.write(new byte[]{0x47, 0x11, 0x00, 0x0F});
                        b.write(lines, i * 16, 16);
                    }
                }
                b.write(p == pages.size() - 1 ? 0x1A : 0x0C);                // last: print+feed, else: print page
            }
            out.write(b.toByteArray());
            out.flush();
            long end = System.currentTimeMillis() + 15000 + 8000L * pages.size();
            while (System.currentTimeMillis() < end && done < pages.size()) {
                byte[] r = readStatus(in, 1500);
                if (r == null) continue;
                int type = r[18] & 0xFF;
                if (type == 0x01) {
                    done++;
                    if (cb != null) cb.page(done);
                } else if (type == 0x02) {
                    String err = errorText(r);
                    Exception e = new Exception(err == null ? "PRINT_ERROR" : err);
                    throw e;
                }
            }
            Thread.sleep(500);
        } catch (Exception e) {
            throw new Exception(e.getMessage() + "|" + done);
        }
        return done;
    }

    /**
     * Prints one label. lines = raster lines, 16 bytes each (128 pins, MSB first = pin 0),
     * one line per dot along the tape.
     */
    public static void print(byte[] lines, int widthMm) throws Exception {
        int n = lines.length / 16;
        if (n == 0) throw new Exception("EMPTY");
        BluetoothDevice d = findPrinter();
        try (BluetoothSocket s = connect(d)) {
            OutputStream out = s.getOutputStream();
            InputStream in = s.getInputStream();
            requestStatus(out);
            byte[] st = readStatus(in, 4000);
            if (st != null) {
                String err = errorText(st);
                if (err != null) throw new Exception(err);
            }
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            b.write(new byte[]{0x1B, 0x69, 0x61, 0x01});                 // raster mode
            b.write(new byte[]{0x1B, 0x69, 0x7A, (byte) 0x84, 0x00, (byte) widthMm, 0x00,
                    (byte) (n & 0xFF), (byte) ((n >> 8) & 0xFF), (byte) ((n >> 16) & 0xFF), (byte) ((n >> 24) & 0xFF),
                    0x00, 0x00});                                             // print information
            b.write(new byte[]{0x1B, 0x69, 0x4D, 0x40});                 // various mode: auto cut
            b.write(new byte[]{0x1B, 0x69, 0x4B, 0x08});                 // advanced mode: no chain printing
            b.write(new byte[]{0x1B, 0x69, 0x64, 0x0E, 0x00});           // margin 14 dots (2 mm)
            b.write(new byte[]{0x4D, 0x02});                             // TIFF compression
            for (int i = 0; i < n; i++) {
                boolean empty = true;
                for (int k = 0; k < 16; k++) if (lines[i * 16 + k] != 0) { empty = false; break; }
                if (empty) {
                    b.write(0x5A);                                        // 'Z' zero raster line
                } else {
                    b.write(new byte[]{0x47, 0x11, 0x00, 0x0F});          // 'G', 17 bytes, literal run of 16
                    b.write(lines, i * 16, 16);
                }
            }
            b.write(0x1A);                                                // print with feeding
            out.write(b.toByteArray());
            out.flush();
            // wait for the printer to report completion (or give it time to finish)
            long end = System.currentTimeMillis() + 15000;
            while (System.currentTimeMillis() < end) {
                byte[] r = readStatus(in, 1500);
                if (r == null) continue;
                int type = r[18] & 0xFF;
                if (type == 0x01) break;                                  // printing completed
                if (type == 0x02) {                                       // error occurred
                    String err = errorText(r);
                    throw new Exception(err == null ? "PRINT_ERROR" : err);
                }
            }
            Thread.sleep(500);
        }
    }
}
